package com.datasoft.uir.auth;

import com.datasoft.uir.auth.TryLimiter.Kind;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** UC1 and UC2. Built in phase 2. */
@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private final LoginService logins;
    private final PasswordLinks links;
    private final Sessions sessions;
    private final TryLimiter limiter;
    private final AppUserRepository users;
    private final CurrentUserService currentUsers;
    private final SettingsService settings;
    private final TaskExecutor background;

    public AuthController(LoginService logins, PasswordLinks links, Sessions sessions, TryLimiter limiter, AppUserRepository users,
            CurrentUserService currentUsers, SettingsService settings, @Qualifier("applicationTaskExecutor") TaskExecutor background) {
        this.logins = logins;
        this.links = links;
        this.sessions = sessions;
        this.limiter = limiter;
        this.users = users;
        this.currentUsers = currentUsers;
        this.settings = settings;
        this.background = background;
    }

    @PostMapping("/auth/login")
    LoginStarted login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return logins.checkPassword(request.email(), request.password(), http.getRemoteAddr());
    }

    @PostMapping("/auth/verify")
    CurrentUserView verifyCode(@Valid @RequestBody CodeRequest request, HttpServletRequest http, HttpServletResponse response) {
        CurrentUser user = logins.checkCode(request.challengeId(), request.code(), http.getRemoteAddr());
        sessions.start(user, http, response);
        return view(user);
    }

    @PostMapping("/auth/resend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resendCode(@Valid @RequestBody ResendRequest request, HttpServletRequest http) {
        logins.sendCodeAgain(request.challengeId(), http.getRemoteAddr());
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest http, HttpServletResponse response) {
        sessions.logOut(http, response);
    }

    @GetMapping("/auth/me")
    CurrentUserView me(@Me CurrentUser user) {
        return view(user);
    }

    @PostMapping("/auth/forgot-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest http) {
        limiter.countIp(Kind.FORGOT_PASSWORD, http.getRemoteAddr());
        limiter.countAccount(Kind.FORGOT_PASSWORD, LoginService.normal(request.email()));
        // Later and not now, so the time of the answer does not show if the email exists.
        background.execute(() -> links.forgot(request.email()));
    }

    @GetMapping("/auth/tokens/{token}")
    TokenView checkToken(@PathVariable String token, HttpServletRequest http) {
        limiter.countIp(Kind.LINK, http.getRemoteAddr());
        return links.check(token);
    }

    @PostMapping("/auth/tokens/{token}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setPassword(@PathVariable String token, @Valid @RequestBody NewPasswordRequest request, HttpServletRequest http) {
        limiter.countIp(Kind.LINK, http.getRemoteAddr());
        // After the commit: the person can log in at once, also after many wrong tries.
        limiter.forget(links.setPassword(token, request.password(), http.getRemoteAddr()));
    }

    @PostMapping("/auth/tokens/{token}/renew")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void renewToken(@PathVariable String token, HttpServletRequest http) {
        limiter.countIp(Kind.FORGOT_PASSWORD, http.getRemoteAddr());
        limiter.countAccount(Kind.LINK, token);
        links.renew(token);
    }

    /** From the profile page. All other sessions end, and this browser gets a new one, so the person stays logged in here. */
    @PutMapping("/me/password")
    CurrentUserView changePassword(@Me CurrentUser me, @Valid @RequestBody ChangePasswordRequest request, HttpServletRequest http, HttpServletResponse response) {
        String email = LoginService.normal(users.findById(me.id()).orElseThrow().getEmail());
        // Otherwise someone at an open computer could guess the password.
        limiter.countAccount(Kind.CHANGE_PASSWORD, email);
        links.changePassword(me.id(), request.currentPassword(), request.newPassword(), http.getRemoteAddr());
        limiter.forget(email);
        CurrentUser now = currentUsers.load(me.id()).orElseThrow();
        sessions.start(now, http, response);
        return view(now);
    }

    /** For a login that was forgotten on another computer, or a lost phone. */
    @PostMapping("/me/logout-others")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logoutOthers(@Me CurrentUser me, HttpServletRequest http) {
        sessions.endOthers(me.id(), http);
    }

    private CurrentUserView view(CurrentUser current) {
        AppUser user = users.findWithClient(current.id()).orElseThrow();
        return new CurrentUserView(user.getId(), user.getFullName(), user.getEmail(), user.getRole(), user.getRole().label(),
                user.getClient() == null ? null : user.getClient().getName(), current.permissions(), "/",
                settings.number(Setting.SESSION_IDLE_MINUTES));
    }

    record LoginRequest(@NotBlank @Email @Size(max = 190) String email, @NotBlank @Size(max = 200) String password) {
    }

    /** The address is half hidden, for example n•••@example.com. */
    record LoginStarted(@NotNull UUID challengeId, @NotNull String sentTo, int codeMinutes) {
    }

    record CodeRequest(@NotNull UUID challengeId, @NotNull @Pattern(regexp = "\\d{6}") String code) {
    }

    record ResendRequest(@NotNull UUID challengeId) {
    }

    record ForgotPasswordRequest(@NotBlank @Email @Size(max = 190) String email) {
    }

    record NewPasswordRequest(@GoodPassword String password) {
    }

    record ChangePasswordRequest(@NotBlank @Size(max = 200) String currentPassword, @GoodPassword String newPassword) {
    }

    record TokenView(boolean usable, TokenPurpose purpose) {
    }

    /** clientName is null for Datasoft people. After idleMinutes without a request, the session is over. */
    record CurrentUserView(long id, @NotNull String fullName, @NotNull String email, @NotNull Role role, @NotNull String roleLabel, String clientName,
            List<String> permissions, @NotNull String homePage, int idleMinutes) {
    }
}
