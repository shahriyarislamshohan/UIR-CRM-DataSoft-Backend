package com.datasoft.uir.notification;

import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.UserStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Saves notifications in the same transaction as the change (10.2). Emails and resending come in phase 9. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class Notifier {

    private static final int TITLE = 200;
    private static final int BODY = 500;

    private final NotificationRepository rows;
    private final AppUserRepository users;
    private final Backups backups;
    private final Clock clock;

    public Notifier(NotificationRepository rows, AppUserRepository users, Backups backups, Clock clock) {
        this.rows = rows;
        this.users = users;
        this.backups = backups;
        this.clock = clock;
    }

    /**
     * title and body must be safe for this reader (10.2, rule 5). During leave days, the backup is told too.
     *
     * @param by the person who did it and gets nothing, or null when UIR did it
     */
    public void tell(AppUser to, Long by, NotificationType type, NotificationLevel level, Ticket ticket, String title, String body) {
        if (to == null) {
            return;
        }
        List<AppUser> people = new ArrayList<>(List.of(to));
        users.backupOnLeave(to.getId(), backups.today()).ifPresent(people::add);
        Instant now = clock.instant();
        for (AppUser person : people) {
            if (person.getId().equals(by) || person.getStatus() == UserStatus.DEACTIVATED) {
                continue;
            }
            Notification row = new Notification();
            row.setUser(person);
            row.setType(type.name());
            row.setLevel(level);
            row.setTicket(ticket);
            row.setTitle(cut(title, TITLE));
            row.setBody(cut(body, BODY));
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            rows.save(row);
        }
    }

    private static String cut(String text, int length) {
        return text == null || text.length() <= length ? text : text.substring(0, length - 1) + "…";
    }
}
