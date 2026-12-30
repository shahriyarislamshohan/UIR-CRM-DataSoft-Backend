package com.datasoft.uir.auth;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import com.datasoft.uir.user.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** UC1 and UC2. Built in phase 2. */
@RestController
@RequestMapping("/api/v1")
public class AuthController {

    @PostMapping("/auth/login")
    LoginStarted login(@Valid @RequestBody LoginRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/auth/verify")
    CurrentUserView verifyCode(@Valid @RequestBody CodeRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/auth/resend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resendCode(@Valid @RequestBody ResendRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout() {
        throw notBuiltYet();
    }

    @GetMapping("/auth/me")
    CurrentUserView me() {
        throw notBuiltYet();
    }

    @PostMapping("/auth/forgot-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/auth/tokens/{token}")
    TokenView checkToken(@PathVariable String token) {
        throw notBuiltYet();
    }

    @PostMapping("/auth/tokens/{token}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setPassword(@PathVariable String token, @Valid @RequestBody NewPasswordRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/auth/tokens/{token}/renew")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void renewToken(@PathVariable String token) {
        throw notBuiltYet();
    }

    record LoginRequest(@NotBlank @Email @Size(max = 190) String email, @NotBlank @Size(max = 200) String password) {
    }

    /** The address is half hidden, for example n•••@example.com. */
    record LoginStarted(UUID challengeId, String sentTo) {
    }

    record CodeRequest(@NotNull UUID challengeId, @NotNull @Pattern(regexp = "\\d{6}") String code) {
    }

    record ResendRequest(@NotNull UUID challengeId) {
    }

    record ForgotPasswordRequest(@NotBlank @Email @Size(max = 190) String email) {
    }

    record NewPasswordRequest(@NotBlank @Size(min = 10, max = 72) String password) {
    }

    record TokenView(boolean usable, TokenPurpose purpose) {
    }

    /** clientName is null for Datasoft people. */
    record CurrentUserView(long id, String fullName, String email, Role role, String roleLabel, String clientName,
            List<String> permissions, String homePage) {
    }
}
