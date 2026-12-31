package com.datasoft.uir.auth;

import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Stops too many tries (9.3). Kept in memory, so it is for one server. With two servers, move it to the database.
 * The IP limit is higher, because a whole office can have one address.
 */
@Component
public class TryLimiter {

    public enum Kind {
        LOGIN,
        CODE,
        RESEND,
        FORGOT_PASSWORD,
        LINK,
        CHANGE_PASSWORD
    }

    static final int PER_ACCOUNT = 10;
    static final int PER_IP = 100;
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int CLEAN_UP_ABOVE = 10_000;

    private record Tries(int count, Instant until) {
    }

    private final Map<String, Tries> tries = new ConcurrentHashMap<>();
    private final Clock clock;

    public TryLimiter(Clock clock) {
        this.clock = clock;
    }

    public void countIp(Kind kind, String ip) {
        count(kind + " ip " + ip, PER_IP);
    }

    /** account: the email as written, also when nobody has it, so the answer does not show which emails exist. */
    public void countAccount(Kind kind, String account) {
        count(accountKey(kind, account), PER_ACCOUNT);
    }

    /** After a good login. The tries of the IP address stay. */
    public void forget(String account) {
        for (Kind kind : Kind.values()) {
            tries.remove(accountKey(kind, account));
        }
    }

    private void count(String key, int limit) {
        Instant now = clock.instant();
        if (tries.size() > CLEAN_UP_ABOVE) {
            tries.values().removeIf(old -> !old.until().isAfter(now));
        }
        Tries all = tries.compute(key, (k, old) -> old == null || !old.until().isAfter(now)
                ? new Tries(1, now.plus(WINDOW)) : new Tries(Math.min(old.count(), limit) + 1, old.until()));
        if (all.count() > limit) {
            throw new ApiException(ErrorCode.TOO_MANY_TRIES, "Please wait 15 minutes and try again.");
        }
    }

    private static String accountKey(Kind kind, String account) {
        return kind + " account " + account;
    }
}
