package com.datasoft.uir.notification;

import com.datasoft.uir.common.job.RowByRow;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Backups;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sends a critical message again when nobody opens it, and then tells the backup person (10.2). */
@Component
public class NotificationJob {

    private final RowByRow rows;
    private final NotificationRepository notifications;
    private final Notifier notifier;
    private final AppUserRepository users;
    private final Backups backups;
    private final SettingsService settings;
    private final Clock clock;

    public NotificationJob(RowByRow rows, NotificationRepository notifications, Notifier notifier, AppUserRepository users, Backups backups,
            SettingsService settings, Clock clock) {
        this.rows = rows;
        this.notifications = notifications;
        this.notifier = notifier;
        this.users = users;
        this.backups = backups;
        this.settings = settings;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT1M")
    public void run() {
        rows.run("NotificationJob", after -> notifications.unopened(clock.instant(), after, RowByRow.MOST),
                id -> notifications.lockUnopened(id, clock.instant()).ifPresent(this::check));
    }

    private void check(Notification row) {
        Instant now = clock.instant();
        boolean over = row.getTicket() != null && (row.getTicket().getStatus() == TicketStatus.SOLVED || row.getTicket().getStatus() == TicketStatus.CLOSED);
        if (over) {
            row.setNextActionAt(null);
        } else if (row.getResentAt() == null) {
            row.setResentAt(now);
            row.setUpdatedAt(now);
            row.setNextActionAt(now.plus(Duration.ofMinutes(settings.number(Setting.NOTIFY_BACKUP_MINUTES))));
            notifier.send(row);
        } else {
            row.setEscalatedAt(now);
            row.setNextActionAt(null);
            // During leave days, the backup got the same message at the same time already.
            if (users.backupOnLeave(row.getUser().getId(), backups.today()).isEmpty()) {
                notifier.tellBackup(row);
            }
        }
    }
}
