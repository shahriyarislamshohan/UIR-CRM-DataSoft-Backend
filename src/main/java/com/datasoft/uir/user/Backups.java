package com.datasoft.uir.user;

import com.datasoft.uir.common.settings.SettingsService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The backup person during leave days (4.3). */
@Service
@Transactional(readOnly = true)
public class Backups {

    private final AppUserRepository users;
    private final SettingsService settings;
    private final Clock clock;

    public Backups(AppUserRepository users, SettingsService settings, Clock clock) {
        this.users = users;
        this.settings = settings;
        this.clock = clock;
    }

    /** The own id, and the ids of the people on leave today who have this person as backup. Use it for every check of "is it theirs". */
    public Set<Long> actingIds(long userId) {
        Set<Long> ids = new TreeSet<>(users.idsOnLeaveWithBackup(userId, today()));
        ids.add(userId);
        return ids;
    }

    /** The day at the office, not in UTC. */
    public LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), settings.zone());
    }
}
