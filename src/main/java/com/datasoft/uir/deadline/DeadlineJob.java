package com.datasoft.uir.deadline;

import com.datasoft.uir.common.job.RowByRow;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.notification.NotificationLevel;
import com.datasoft.uir.notification.NotificationType;
import com.datasoft.uir.notification.Notifier;
import com.datasoft.uir.notification.Notifier.Line;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAssignment;
import com.datasoft.uir.ticket.domain.TicketAssignmentRepository;
import com.datasoft.uir.ticket.domain.TicketRepository;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Reminders before a deadline, and the message when it is missed (UC20 and 6.4). */
@Component
public class DeadlineJob {

    private final RowByRow rows;
    private final TicketRepository tickets;
    private final TicketDeadlineRepository deadlines;
    private final TicketAssignmentRepository assignments;
    private final DeadlineService service;
    private final AppUserRepository users;
    private final SettingsService settings;
    private final Notifier notifier;
    private final Clock clock;

    public DeadlineJob(RowByRow rows, TicketRepository tickets, TicketDeadlineRepository deadlines, TicketAssignmentRepository assignments,
            DeadlineService service, AppUserRepository users, SettingsService settings, Notifier notifier, Clock clock) {
        this.rows = rows;
        this.tickets = tickets;
        this.deadlines = deadlines;
        this.assignments = assignments;
        this.service = service;
        this.users = users;
        this.settings = settings;
        this.notifier = notifier;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT1M")
    public void run() {
        rows.run("DeadlineJob", after -> deadlines.ticketsWithWork(clock.instant(), after, RowByRow.MOST), this::check);
    }

    /** The ticket first and its deadline second, as in every action. A ticket that someone changes now waits for the next run. */
    private void check(long ticketId) {
        tickets.lockIfFree(ticketId).ifPresent(ticket -> deadlines.lockActive(ticketId).filter(row -> row.getPausedAt() == null)
                .ifPresent(row -> check(ticket, row, clock.instant())));
    }

    private void check(Ticket ticket, TicketDeadline row, Instant now) {
        if (row.getBreachedAt() != null) {
            if (row.getEscalatedAt() == null && row.getEscalateAt() != null && !row.getEscalateAt().isAfter(now)) {
                escalate(ticket, row, now);
            }
        } else if (DeadlineService.lateAt(row, now)) {
            row.setBreachedAt(now);
            // The older reminders are not interesting any more, for example after the server was down.
            markReminders(row, now);
            if (missedBefore(row)) {
                escalate(ticket, row, now);
            } else {
                row.setEscalateAt(lastDate(row.getDueAt(), now));
                tell(ticket, lateFor(ticket, "Deadline missed: "), NotificationType.DEADLINE_MISSED, NotificationLevel.CRITICAL);
            }
        } else if (row.getSent75At() == null && !row.getRemind75At().isAfter(now)) {
            markReminders(row, now);
            tell(ticket, workers(ticket, true, "Three quarters of the time is used: "), NotificationType.DEADLINE_NEAR, NotificationLevel.IMPORTANT);
        } else if (row.getSent50At() == null && !row.getRemind50At().isAfter(now)) {
            row.setSent50At(now);
            tell(ticket, workers(ticket, false, "Half of the time is used: "), NotificationType.DEADLINE_NEAR, NotificationLevel.SMALL);
        }
    }

    /** The time for giving a new date. When UIR notices the miss much later, people get the whole time from now on: they did not know it. */
    private Instant lastDate(Instant due, Instant now) {
        Duration time = Duration.ofMinutes(settings.number(Setting.NO_NEW_DATE_MINUTES));
        WorkCalendar calendar = service.calendar();
        Instant last = calendar.addWorking(due, time);
        return last.isAfter(now) ? last : calendar.addWorking(now, time);
    }

    private static void markReminders(TicketDeadline row, Instant now) {
        if (row.getSent50At() == null) {
            row.setSent50At(now);
        }
        if (row.getSent75At() == null) {
            row.setSent75At(now);
        }
    }

    /** Only dates of the same work count. A new date always has a reason, and the first date of a plan never has one. */
    private boolean missedBefore(TicketDeadline row) {
        List<TicketDeadline> older = deadlines.before(row.getTicket().getId(), row.getCycleNo());
        TicketDeadline current = row;
        for (TicketDeadline before : older) {
            if (current.getChangeReason() == null) {
                return false;
            }
            if (before.getState() == DeadlineState.MISSED) {
                return true;
            }
            current = before;
        }
        return false;
    }

    private void escalate(Ticket ticket, TicketDeadline row, Instant now) {
        row.setEscalatedAt(now);
        List<Line> lines = new ArrayList<>(lateFor(ticket, "Still late: "));
        if (ticket.getRoute() != TicketRoute.INTERNAL) {
            String title = "Still late: " + ticket.getTicketNo();
            users.others(0, Role.OVERALL_ADMIN, null, UserStatus.ACTIVE).forEach(user -> lines.add(new Line(user, title, ticket.getTitle())));
            clientAdmins(ticket).forEach(user -> lines.add(new Line(user, title, "Datasoft must give a new date and the reason.")));
        }
        tell(ticket, lines, NotificationType.DEADLINE_MISSED, NotificationLevel.CRITICAL);
    }

    private void tell(Ticket ticket, List<Line> lines, NotificationType type, NotificationLevel level) {
        notifier.tellAll(lines, type, level, ticket);
    }

    /** Who works on it. withLead: also the person who gave the work. */
    private List<Line> workers(Ticket ticket, boolean withLead, String text) {
        String title = text + ticket.getTicketNo();
        List<Line> lines = new ArrayList<>();
        switch (ticket.getRoute()) {
            case INTERNAL -> {
                lines.add(new Line(ticket.getInternalSolver(), title, ticket.getTitle()));
                if (withLead) {
                    lines.add(new Line(ticket.getSupervisor(), title, ticket.getTitle()));
                }
            }
            case DATASOFT_GENERAL -> lines.add(new Line(ticket.getGeneralAdmin(), title, ticket.getTitle()));
            case DATASOFT_DEV -> {
                assignments.active(ticket.getId()).stream().map(TicketAssignment::getDeveloper).forEach(user -> lines.add(new Line(user, title, ticket.getTitle())));
                if (withLead) {
                    lines.add(new Line(ticket.getPm(), title, ticket.getTitle()));
                }
            }
        }
        return lines;
    }

    /** The first line of a person counts, so whoever must give the new date comes first. Nobody at Datasoft hears about work inside the client. */
    private List<Line> lateFor(Ticket ticket, String text) {
        String title = text + ticket.getTicketNo();
        List<Line> lines = new ArrayList<>();
        if (ticket.getRoute() == TicketRoute.INTERNAL) {
            lines.addAll(workers(ticket, true, text));
            clientAdmins(ticket).forEach(user -> lines.add(new Line(user, title, ticket.getTitle())));
            return lines;
        }
        String needed = "Write the reason and give a new date.";
        lines.add(new Line(ticket.getRoute() == TicketRoute.DATASOFT_GENERAL ? ticket.getGeneralAdmin() : ticket.getPm(), title, needed));
        lines.addAll(workers(ticket, false, text));
        lines.add(new Line(ticket.getAnalyzer(), title, ticket.getTitle()));
        users.others(0, Role.DATASOFT_ADMIN, null, UserStatus.ACTIVE).forEach(user -> lines.add(new Line(user, title, ticket.getTitle())));
        lines.add(new Line(ticket.getSupervisor(), title, "Datasoft must give a new date and the reason."));
        return lines;
    }

    private List<AppUser> clientAdmins(Ticket ticket) {
        return users.others(0, Role.CLIENT_ADMIN, ticket.getClient().getId(), UserStatus.ACTIVE);
    }
}
