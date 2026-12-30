package com.datasoft.uir.notification;

import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.live.Live;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.UserStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Saves notifications and their emails in the same transaction as the change (10.2). OutboxJob sends the emails later. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class Notifier {

    private static final int TITLE = 200;
    private static final int BODY = 500;

    private final NotificationRepository rows;
    private final AppUserRepository users;
    private final Backups backups;
    private final Preferences preferences;
    private final Outbox outbox;
    private final SettingsService settings;
    private final Live live;
    private final Clock clock;

    public Notifier(NotificationRepository rows, AppUserRepository users, Backups backups, Preferences preferences, Outbox outbox,
            SettingsService settings, Live live, Clock clock) {
        this.rows = rows;
        this.users = users;
        this.backups = backups;
        this.preferences = preferences;
        this.outbox = outbox;
        this.settings = settings;
        this.live = live;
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
            if (person.getId().equals(by) || person.getStatus() == UserStatus.DEACTIVATED || !preferences.inApp(person.getId(), type, level)) {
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
            if (level == NotificationLevel.CRITICAL) {
                row.setNextActionAt(now.plus(Duration.ofMinutes(settings.number(Setting.NOTIFY_RESEND_MINUTES))));
            }
            rows.save(row);
            send(row);
            live.notification(person.getId());
        }
    }

    /** By email, and by SMS when it is critical. Someone who has not set a password yet gets only the invitation. */
    void send(Notification row) {
        AppUser person = row.getUser();
        NotificationType type = NotificationType.valueOf(row.getType());
        if (person.getStatus() != UserStatus.ACTIVE) {
            return;
        }
        if (preferences.email(person.getId(), type, row.getLevel())) {
            outbox.notification(person, row);
        }
        if (preferences.sms(type, row.getLevel()) && person.getPhone() != null && !person.getPhone().isBlank()) {
            outbox.sms(person.getPhone(), row);
        }
    }

    /**
     * Nobody opened a critical message two times. The backup hears of it without the text and without a name: the first text was
     * written for another reader, and nobody may learn from it who develops the ticket.
     */
    void tellBackup(Notification unopened) {
        AppUser backup = unopened.getUser().getBackupUser();
        if (backup == null || backup.getStatus() == UserStatus.DEACTIVATED) {
            return;
        }
        String about = unopened.getTicket() == null ? "" : ": " + unopened.getTicket().getTicketNo();
        Instant now = clock.instant();
        Notification row = new Notification();
        row.setUser(backup);
        row.setType(unopened.getType());
        row.setLevel(NotificationLevel.CRITICAL);
        row.setTitle(cut("An urgent message was not opened" + about, TITLE));
        row.setBody("A colleague who has you as backup did not open it. Please call them.");
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        rows.save(row);
        send(row);
        live.notification(backup.getId());
    }

    /** The person has this chat open. */
    public void chatRead(long userId, long ticketId, String channel) {
        rows.markGroupRead(userId, chatKey(ticketId, channel), clock.instant());
    }

    private static String chatKey(long ticketId, String channel) {
        return "chat:" + ticketId + ":" + channel;
    }

    /** Messages of one chat that come close together are one line with a number (10.2). */
    public void tellChat(AppUser to, Ticket ticket, String channel) {
        if (to.getStatus() == UserStatus.ACTIVE && preferences.inApp(to.getId(), NotificationType.CHAT_MESSAGE, NotificationLevel.SMALL)) {
            rows.addChatMessage(to.getId(), ticket.getId(), ticket.getTicketNo(), cut(ticket.getTitle(), BODY), chatKey(ticket.getId(), channel), clock.instant());
            live.notification(to.getId());
        }
    }

    private static String cut(String text, int length) {
        return text == null || text.length() <= length ? text : text.substring(0, length - 1) + "…";
    }
}
