package com.datasoft.uir.ticket.action;

import com.datasoft.uir.common.job.RowByRow;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.notification.NotificationLevel;
import com.datasoft.uir.notification.NotificationType;
import com.datasoft.uir.notification.Notifier;
import com.datasoft.uir.notification.Notifier.Line;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketRepository;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** When the supervisor does not check a ticket in time (UC8). One reminder, until the next step of the ticket. */
@Component
public class IdleReviewJob {

    private final RowByRow rows;
    private final TicketRepository tickets;
    private final DeadlineService deadlines;
    private final AppUserRepository users;
    private final Backups backups;
    private final SettingsService settings;
    private final Notifier notifier;
    private final JdbcClient jdbc;
    private final Clock clock;

    public IdleReviewJob(RowByRow rows, TicketRepository tickets, DeadlineService deadlines, AppUserRepository users, Backups backups,
            SettingsService settings, Notifier notifier, JdbcClient jdbc, Clock clock) {
        this.rows = rows;
        this.tickets = tickets;
        this.deadlines = deadlines;
        this.users = users;
        this.backups = backups;
        this.settings = settings;
        this.notifier = notifier;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT5M")
    public void run() {
        rows.run("IdleReviewJob", after -> tickets.uncheckedSince(clock.instant().minus(limit()), after, RowByRow.MOST), this::check);
    }

    private Duration limit() {
        return Duration.ofMinutes(settings.number(Setting.REVIEW_REMIND_MINUTES));
    }

    private void check(long ticketId) {
        Instant now = clock.instant();
        tickets.lockIfFree(ticketId)
                // Only working time counts, so a ticket from Thursday evening is not late on Friday.
                .filter(ticket -> deadlines.calendar().workingBetween(ticket.getWaitingSince(), now).compareTo(limit()) >= 0)
                // Says 0 when it was checked or reminded in the meantime.
                .filter(ticket -> markReminded(ticketId, now))
                .ifPresent(this::remind);
    }

    /** Without a new version and without a new "updated at": a reminder is no change, and must not disturb someone who has the ticket open. */
    private boolean markReminded(long ticketId, Instant now) {
        return jdbc.sql("UPDATE ticket SET idle_reminded_at = ?, updated_at = updated_at WHERE id = ? AND idle_reminded_at IS NULL AND status IN ('NEW', 'IN_REVIEW')")
                .params(LocalDateTime.ofInstant(now, ZoneOffset.UTC), ticketId).update() == 1;
    }

    private void remind(Ticket ticket) {
        String title = "Nobody has checked this yet: " + ticket.getTicketNo();
        AppUser supervisor = ticket.getSupervisor();
        List<Line> lines = new ArrayList<>(List.of(new Line(supervisor, title, ticket.getTitle())));
        if (users.isOnLeave(supervisor.getId(), backups.today()) && users.backupOnLeave(supervisor.getId(), backups.today()).isEmpty()) {
            // Otherwise nobody would read it. The administrator can pass the ticket to someone else (UC8).
            users.others(0, Role.CLIENT_ADMIN, ticket.getClient().getId(), UserStatus.ACTIVE).forEach(user -> lines.add(new Line(user, title, ticket.getTitle())));
        }
        notifier.tellAll(lines, NotificationType.NEEDS_ME, NotificationLevel.IMPORTANT, ticket);
    }
}
