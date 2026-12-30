package com.datasoft.uir.notification;

import com.datasoft.uir.common.job.RowByRow;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.live.Live;
import com.datasoft.uir.ticket.access.TicketAccess;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.user.AppUserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sends a critical message again when nobody opens it, and then tells the backup person (10.2). */
@Component
public class NotificationJob {

    private final RowByRow rows;
    private final NotificationRepository notifications;
    private final Notifier notifier;
    private final AppUserRepository users;
    private final TicketAccess access;
    private final SettingsService settings;
    private final Live live;
    private final Clock clock;

    public NotificationJob(RowByRow rows, NotificationRepository notifications, Notifier notifier, AppUserRepository users, TicketAccess access,
            SettingsService settings, Live live, Clock clock) {
        this.rows = rows;
        this.notifications = notifications;
        this.notifier = notifier;
        this.users = users;
        this.access = access;
        this.settings = settings;
        this.live = live;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT1M")
    public void run() {
        rows.run("NotificationJob", after -> notifications.unopened(clock.instant(), after, RowByRow.MOST),
                id -> notifications.lockUnopened(id, clock.instant()).ifPresent(this::check));
    }

    /** The work is done, so an older alarm is not needed. A dispute can still need a decision after that. */
    private static boolean isOver(Ticket ticket, Instant told) {
        if (ticket.getStatus() != TicketStatus.SOLVED && ticket.getStatus() != TicketStatus.CLOSED) {
            return false;
        }
        Instant done = ticket.getSolvedAt() == null ? ticket.getClosedAt() : ticket.getSolvedAt();
        return done == null || !told.isAfter(done);
    }

    private void check(Notification row) {
        Instant now = clock.instant();
        Ticket ticket = row.getTicket();
        if (ticket != null && (isOver(ticket, row.getCreatedAt()) || !access.canSee(row.getUser(), ticket))) {
            row.setNextActionAt(null);
        } else if (row.getResentAt() == null) {
            row.setResentAt(now);
            row.setUpdatedAt(now);
            row.setNextActionAt(now.plus(Duration.ofMinutes(settings.number(Setting.NOTIFY_BACKUP_MINUTES))));
            notifier.send(row);
            live.notification(row.getUser().getId());
        } else {
            row.setEscalatedAt(now);
            row.setNextActionAt(null);
            // During leave days, the backup got the same message at the same time already. The day of the message counts, not today.
            LocalDate day = LocalDate.ofInstant(row.getCreatedAt(), settings.zone());
            if (users.backupOnLeave(row.getUser().getId(), day).isEmpty()) {
                notifier.tellBackup(row);
            }
        }
    }
}
