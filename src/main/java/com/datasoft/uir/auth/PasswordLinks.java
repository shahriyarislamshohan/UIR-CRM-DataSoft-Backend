package com.datasoft.uir.auth;

import com.datasoft.uir.auth.AuthController.TokenView;
import com.datasoft.uir.common.Secrets;
import com.datasoft.uir.common.audit.AuditEntry;
import com.datasoft.uir.common.audit.AuditLogService;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.config.UirProperties;
import com.datasoft.uir.notification.EmailTemplate;
import com.datasoft.uir.notification.Outbox;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.UserStatus;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Invitations and links for a forgotten password (UC2). A link is only ever sent by email, never in an API answer. */
@Service
@Transactional
public class PasswordLinks {

    private final UserTokenRepository tokens;
    private final AppUserRepository users;
    private final LoginChallengeRepository challenges;
    private final Sessions sessions;
    private final PasswordEncoder passwords;
    private final Secrets secrets;
    private final SettingsService settings;
    private final Outbox outbox;
    private final AuditLogService audit;
    private final UirProperties properties;
    private final Clock clock;

    public PasswordLinks(UserTokenRepository tokens, AppUserRepository users, LoginChallengeRepository challenges, Sessions sessions,
            PasswordEncoder passwords, Secrets secrets, SettingsService settings, Outbox outbox, AuditLogService audit,
            UirProperties properties, Clock clock) {
        this.tokens = tokens;
        this.users = users;
        this.challenges = challenges;
        this.sessions = sessions;
        this.passwords = passwords;
        this.secrets = secrets;
        this.settings = settings;
        this.outbox = outbox;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    /** A new person gets an invitation, an active person a link for a new password, and nobody else gets anything. */
    public void send(AppUser user) {
        boolean invited = user.getStatus() == UserStatus.INVITED && (user.getClient() == null || user.getClient().isActive());
        if (!invited && !user.mayLogIn()) {
            return;
        }
        int time = settings.number(invited ? Setting.INVITE_HOURS : Setting.RESET_MINUTES);
        String token = secrets.newToken();
        UserToken row = new UserToken();
        row.setUser(user);
        row.setPurpose(invited ? TokenPurpose.INVITE : TokenPurpose.PASSWORD_RESET);
        row.setTokenHash(secrets.hashToken(token));
        row.setExpiresAt(clock.instant().plus(invited ? Duration.ofHours(time) : Duration.ofMinutes(time)));
        tokens.save(row);
        outbox.email(user.getEmail(), invited ? EmailTemplate.INVITE : EmailTemplate.PASSWORD_RESET,
                Map.of("name", user.getFullName(), invited ? "hours" : "minutes", String.valueOf(time)),
                properties.baseUrl() + "/set-password/" + token);
    }

    /** For an account that is turned off: sessions, codes and links end at once. */
    public void closeEverything(long userId) {
        Instant now = clock.instant();
        tokens.cancelOpen(userId, now);
        challenges.cancelOpen(userId, now);
        sessions.endAll(userId);
    }

    public void forgot(String writtenEmail) {
        String email = LoginService.normal(writtenEmail);
        users.findByEmail(email).filter(user -> LoginService.normal(user.getEmail()).equals(email)).ifPresent(this::send);
    }

    @Transactional(readOnly = true)
    public TokenView check(String token) {
        return tokens.findByHash(secrets.hashToken(token)).filter(this::usable)
                .map(row -> new TokenView(true, row.getPurpose())).orElse(new TokenView(false, null));
    }

    /** For an old or used link. The new one goes to the email of the account, so an old link in wrong hands is useless. */
    public void renew(String token) {
        tokens.findByHash(secrets.hashToken(token)).map(UserToken::getUser).ifPresent(this::send);
    }

    /** Gives back the email of the account. */
    public String setPassword(String token, String password, String ip) {
        String hash = secrets.hashToken(token);
        Long userId = tokens.userIdByHash(hash).orElseThrow(PasswordLinks::expired);
        // First the person, then the link: the same order as a login, so two requests never wait for each other for ever.
        AppUser user = users.lockById(userId).orElseThrow();
        UserToken row = tokens.lockByHash(hash).filter(this::usable).orElseThrow(PasswordLinks::expired);
        Instant now = clock.instant();
        boolean first = row.getPurpose() == TokenPurpose.INVITE;
        user.setStatus(UserStatus.ACTIVE);
        saveNew(user, password, first ? "ACCOUNT_ACTIVATED" : "PASSWORD_CHANGED", now, ip);
        return LoginService.normal(user.getEmail());
    }

    /** A person who is logged in and knows the password. Ends all sessions, also the one of this request. */
    public void changePassword(long userId, String current, String password, String ip) {
        AppUser user = users.lockById(userId).orElseThrow();
        // bcrypt reads only 72 bytes, so a longer text is never right.
        if (current.getBytes(StandardCharsets.UTF_8).length > 72 || !passwords.matches(current, user.getPasswordHash())) {
            throw new ApiException(ErrorCode.RULE_BROKEN, "The current password is not right.");
        }
        if (current.equals(password)) {
            throw new ApiException(ErrorCode.RULE_BROKEN, "The new password must be different from the current one.");
        }
        saveNew(user, password, "PASSWORD_CHANGED", clock.instant(), ip);
    }

    /** Old links, codes and sessions are over with the old password (9.2). */
    private void saveNew(AppUser user, String password, String action, Instant now, String ip) {
        user.setPasswordHash(passwords.encode(password));
        user.setFailedLogins(0);
        user.setLockedUntil(null);
        tokens.cancelOpen(user.getId(), now);
        challenges.cancelOpen(user.getId(), now);
        sessions.endAll(user.getId());
        audit.record(new AuditEntry(user.getId(), user.getRole(), user.getClient() == null ? null : user.getClient().getId(), action, "app_user",
                user.getId().toString(), null, ip));
    }

    /** An invitation is only for a new person, and a reset only for an active one. */
    private boolean usable(UserToken row) {
        AppUser user = row.getUser();
        boolean companyActive = user.getClient() == null || user.getClient().isActive();
        UserStatus needed = row.getPurpose() == TokenPurpose.INVITE ? UserStatus.INVITED : UserStatus.ACTIVE;
        return row.getUsedAt() == null && row.getExpiresAt().isAfter(clock.instant()) && user.getStatus() == needed && companyActive;
    }

    private static ApiException expired() {
        return new ApiException(ErrorCode.LINK_EXPIRED, "Please ask for a new link.");
    }
}
