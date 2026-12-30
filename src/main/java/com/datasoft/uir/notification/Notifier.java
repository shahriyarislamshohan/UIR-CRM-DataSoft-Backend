package com.datasoft.uir.notification;

import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.UserStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        send(List.of(new Line(to, title, body)), by, type, level, ticket);
    }

    /** What one person reads. to can be null, then nobody gets it. */
    public record Line(AppUser to, String title, String body) {
    }

    /** From UIR itself. When someone is in the list more than once, or is the backup of someone in it, only their first line counts. */
    public void tellAll(List<Line> lines, NotificationType type, NotificationLevel level, Ticket ticket) {
        send(lines, null, type, level, ticket);
    }

    private void send(List<Line> lines, Long by, NotificationType type, NotificationLevel level, Ticket ticket) {
        Map<Long, Line> people = new LinkedHashMap<>();
        for (Line line : lines) {
            if (line.to() != null) {
                people.putIfAbsent(line.to().getId(), line);
                // Right after the person, so the backup of someone who must act reads what to do.
                users.backupOnLeave(line.to().getId(), backups.today())
                        .ifPresent(backup -> people.putIfAbsent(backup.getId(), new Line(backup, line.title(), line.body())));
            }
        }
        Instant now = clock.instant();
        for (Line line : people.values()) {
            AppUser person = line.to();
            if (person.getId().equals(by) || person.getStatus() == UserStatus.DEACTIVATED) {
                continue;
            }
            Notification row = new Notification();
            row.setUser(person);
            row.setType(type.name());
            row.setLevel(level);
            row.setTicket(ticket);
            row.setTitle(cut(line.title(), TITLE));
            row.setBody(cut(line.body(), BODY));
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            rows.save(row);
        }
    }

    private static String cut(String text, int length) {
        return text == null || text.length() <= length ? text : text.substring(0, length - 1) + "…";
    }
}
