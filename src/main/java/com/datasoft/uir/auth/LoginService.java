package com.datasoft.uir.auth;

import com.datasoft.uir.auth.AuthController.LoginStarted;
import com.datasoft.uir.auth.TryLimiter.Kind;
import com.datasoft.uir.common.Secrets;
import com.datasoft.uir.common.audit.AuditEntry;
import com.datasoft.uir.common.audit.AuditLogService;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.notification.EmailTemplate;
import com.datasoft.uir.notification.Outbox;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The login steps (9.1). A refused try changes the database too: it is counted. So the work runs in a transaction that
 * gives back a result, and the exception comes after the commit. An exception inside would undo the count.
 */
@Service
public class LoginService {

    private static final int CODE_TRIES = 5;
    private static final int RESENDS = 3;
    private static final Duration RESEND_WAIT = Duration.ofSeconds(60);
    /** After this time without a new code, the person starts again with the password. */
    private static final Duration CHALLENGE_LIFE = Duration.ofMinutes(30);
    private static final int BCRYPT_BYTES = 72;
    private static final List<String> NUMBERS = List.of("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten");

    private final AppUserRepository users;
    private final LoginChallengeRepository challenges;
    private final CurrentUserService currentUsers;
    private final PasswordEncoder passwords;
    private final Secrets secrets;
    private final SettingsService settings;
    private final Outbox outbox;
    private final AuditLogService audit;
    private final TryLimiter limiter;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final String hashOfNobody;
    private final Lock[] doors = Stream.generate(ReentrantLock::new).limit(256).toArray(Lock[]::new);

    public LoginService(AppUserRepository users, LoginChallengeRepository challenges, CurrentUserService currentUsers,
            PasswordEncoder passwords, Secrets secrets, SettingsService settings, Outbox outbox, AuditLogService audit, TryLimiter limiter,
            Clock clock, PlatformTransactionManager transactions) {
        this.users = users;
        this.challenges = challenges;
        this.currentUsers = currentUsers;
        this.passwords = passwords;
        this.secrets = secrets;
        this.settings = settings;
        this.outbox = outbox;
        this.audit = audit;
        this.limiter = limiter;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactions);
        this.hashOfNobody = passwords.encode(secrets.newToken());
    }

    /** started is null when the login is refused. lockedUntil is set only when the password is right. */
    private record PasswordResult(LoginStarted started, Instant lockedUntil) {
    }

    public LoginStarted checkPassword(String writtenEmail, String password, String ip) {
        String email = normal(writtenEmail);
        limiter.countIp(Kind.LOGIN, ip);
        limiter.countAccount(Kind.LOGIN, email);
        PasswordResult result;
        // One try at a time for each written email, also when nobody has it. Otherwise only tries for a real account wait
        // for each other (the row lock), and the time of the answers shows which emails exist.
        Lock door = doors[Math.floorMod(email.hashCode(), doors.length)];
        door.lock();
        try {
            result = transaction.execute(status -> checkPasswordNow(email, password, ip));
        } finally {
            door.unlock();
        }
        if (result.lockedUntil() != null) {
            throw locked(result.lockedUntil());
        }
        if (result.started() == null) {
            throw new ApiException(ErrorCode.WRONG_LOGIN, "The email or password is not right. Please try again.");
        }
        return result.started();
    }

    private PasswordResult checkPasswordNow(String email, String password, String ip) {
        Instant now = clock.instant();
        // MySQL finds "josé" for "jose". Only the exact address counts.
        AppUser user = users.lockByEmail(email).filter(found -> normal(found.getEmail()).equals(email)).orElse(null);
        // Always one password check, so the time of the answer does not show if the email exists.
        boolean known = user != null && user.mayLogIn() && user.getPasswordHash() != null;
        boolean right = matches(password, known ? user.getPasswordHash() : hashOfNobody) && known;
        PasswordResult refused = new PasswordResult(null, null);
        if (!known) {
            return refused;
        }
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            return right ? new PasswordResult(null, user.getLockedUntil()) : refused;
        }
        if (!right) {
            countWrongPassword(user, now, ip);
            return refused;
        }
        user.setFailedLogins(0);
        user.setLockedUntil(null);
        challenges.cancelOpen(user.getId(), now);
        LoginChallenge challenge = new LoginChallenge();
        challenge.setId(UUID.randomUUID().toString());
        challenge.setUser(user);
        newCode(challenge, now);
        challenges.save(challenge);
        return new PasswordResult(new LoginStarted(UUID.fromString(challenge.getId()), halfHidden(user.getEmail()),
                settings.number(Setting.LOGIN_CODE_MINUTES)), null);
    }

    private boolean matches(String password, String hash) {
        // bcrypt reads only 72 bytes. A longer text is never right, but takes the same time.
        boolean tooLong = password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_BYTES;
        return passwords.matches(tooLong ? "x" : password, hash) && !tooLong;
    }

    private void countWrongPassword(AppUser user, Instant now, String ip) {
        user.setFailedLogins(user.getFailedLogins() + 1);
        if (user.getFailedLogins() < settings.number(Setting.LOGIN_MAX_FAILURES)) {
            return;
        }
        Instant until = now.plus(Duration.ofMinutes(settings.number(Setting.LOGIN_LOCK_MINUTES)));
        user.setFailedLogins(0);
        user.setLockedUntil(until);
        outbox.email(user.getEmail(), EmailTemplate.ACCOUNT_LOCKED, Map.of("name", user.getFullName(), "until", clockTime(until)), null);
        audit.record(new AuditEntry(null, null, user.getClient() == null ? null : user.getClient().getId(), "ACCOUNT_LOCKED", "app_user",
                user.getId().toString(), Map.of("until", until.toString()), ip));
    }

    private ApiException locked(Instant until) {
        long minutes = Math.max(1, (Duration.between(clock.instant(), until).toSeconds() + 59) / 60);
        int failures = settings.number(Setting.LOGIN_MAX_FAILURES);
        String times = failures < NUMBERS.size() ? NUMBERS.get(failures) : String.valueOf(failures);
        return new ApiException(ErrorCode.ACCOUNT_LOCKED, "This account is locked for " + minutes + (minutes == 1 ? " minute" : " minutes"),
                "The password was wrong " + times + (failures == 1 ? " time" : " times") + ". You can log in again at " + clockTime(until)
                        + ", or reset your password now.");
    }

    public CurrentUser checkCode(UUID challengeId, String code, String ip) {
        limiter.countIp(Kind.CODE, ip);
        countAccountOf(challengeId, Kind.CODE);
        CurrentUser user = transaction.execute(status -> checkCodeNow(challengeId.toString(), code));
        if (user == null) {
            throw new ApiException(ErrorCode.WRONG_CODE, "This code is not right or is too old. Please try again.");
        }
        return user;
    }

    private CurrentUser checkCodeNow(String challengeId, String code) {
        Instant now = clock.instant();
        LoginChallenge challenge = lock(challengeId);
        if (challenge == null || challenge.getUsedAt() != null || !challenge.getExpiresAt().isAfter(now)
                || challenge.getAttempts() >= CODE_TRIES) {
            return null;
        }
        if (!secrets.codeFits(challengeId, code, challenge.getCodeHash())) {
            challenge.setAttempts(challenge.getAttempts() + 1);
            return null;
        }
        challenge.setUsedAt(now);
        AppUser user = challenge.getUser();
        CurrentUser current = currentUsers.load(user.getId()).orElse(null);
        if (current != null) {
            user.setLastLoginAt(now);
            limiter.forget(normal(user.getEmail()));
        }
        return current;
    }

    public void sendCodeAgain(UUID challengeId, String ip) {
        limiter.countIp(Kind.RESEND, ip);
        countAccountOf(challengeId, Kind.RESEND);
        transaction.executeWithoutResult(status -> {
            Instant now = clock.instant();
            LoginChallenge challenge = lock(challengeId.toString());
            // An old code may be sent again: a slow email is a normal reason to ask.
            if (challenge == null || challenge.getUsedAt() != null || !challenge.getLastSentAt().plus(CHALLENGE_LIFE).isAfter(now)
                    || !challenge.getUser().mayLogIn()) {
                throw new ApiException(ErrorCode.WRONG_CODE, "Please go back and log in again.");
            }
            if (challenge.getResendCount() >= RESENDS) {
                throw new ApiException(ErrorCode.TOO_MANY_TRIES, "We sent the code " + RESENDS + " more times. Please go back and log in again.");
            }
            if (challenge.getLastSentAt().plus(RESEND_WAIT).isAfter(now)) {
                throw new ApiException(ErrorCode.TOO_MANY_TRIES, "Please wait " + RESEND_WAIT.toSeconds() + " seconds before you ask again.");
            }
            challenge.setResendCount(challenge.getResendCount() + 1);
            newCode(challenge, now);
        });
    }

    /** First the person, then the code: the same order as checkPasswordNow, so two requests never wait for each other for ever. */
    private LoginChallenge lock(String challengeId) {
        return challenges.userIdOf(challengeId).flatMap(users::lockById).flatMap(user -> challenges.lockById(challengeId)).orElse(null);
    }

    /** The new code has its own five tries. The limit for the account stops endless guessing. */
    private void newCode(LoginChallenge challenge, Instant now) {
        String code = secrets.newCode();
        int minutes = settings.number(Setting.LOGIN_CODE_MINUTES);
        challenge.setCodeHash(secrets.hashCode(challenge.getId(), code));
        challenge.setAttempts(0);
        challenge.setLastSentAt(now);
        challenge.setExpiresAt(now.plus(Duration.ofMinutes(minutes)));
        AppUser user = challenge.getUser();
        outbox.email(user.getEmail(), EmailTemplate.LOGIN_CODE, Map.of("name", user.getFullName(), "minutes", String.valueOf(minutes)), code);
    }

    private void countAccountOf(UUID challengeId, Kind kind) {
        String email = transaction.execute(status -> challenges.findById(challengeId.toString())
                .map(challenge -> normal(challenge.getUser().getEmail())).orElse(null));
        if (email != null) {
            limiter.countAccount(kind, email);
        }
    }

    private String clockTime(Instant time) {
        return DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).withZone(settings.zone()).format(time).toLowerCase(Locale.ROOT);
    }

    static String normal(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    static String halfHidden(String email) {
        return email.substring(0, 1) + "•••" + email.substring(email.indexOf('@'));
    }
}
