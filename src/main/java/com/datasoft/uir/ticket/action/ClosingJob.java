package com.datasoft.uir.ticket.action;

import com.datasoft.uir.common.job.RowByRow;
import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.live.Live;
import com.datasoft.uir.notification.NotificationLevel;
import com.datasoft.uir.notification.NotificationType;
import com.datasoft.uir.notification.Notifier;
import com.datasoft.uir.notification.Notifier.Line;
import com.datasoft.uir.ticket.domain.ActorRole;
import com.datasoft.uir.ticket.domain.CloseReason;
import com.datasoft.uir.ticket.domain.ReporterFeedback;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketEvent;
import com.datasoft.uir.ticket.domain.TicketRepository;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Reminds the client to check a fix, and closes the ticket when nobody answers (5.6). */
@Component
public class ClosingJob {

    private final RowByRow rows;
    private final TicketRepository tickets;
    private final DeadlineService deadlines;
    private final Notifier notifier;
    private final Live live;
    private final JdbcClient jdbc;
    private final EntityManager em;
    private final Clock clock;

    public ClosingJob(RowByRow rows, TicketRepository tickets, DeadlineService deadlines, Notifier notifier, Live live, JdbcClient jdbc, EntityManager em, Clock clock) {
        this.rows = rows;
        this.tickets = tickets;
        this.deadlines = deadlines;
        this.notifier = notifier;
        this.live = live;
        this.jdbc = jdbc;
        this.em = em;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT5M")
    public void run() {
        rows.run("ClosingJob", after -> tickets.toRemindOrClose(clock.instant(), after, RowByRow.MOST), this::check);
    }

    private void check(long ticketId) {
        Instant now = clock.instant();
        tickets.lockIfFree(ticketId).filter(ticket -> ticket.getStatus() == TicketStatus.SOLVED).ifPresent(ticket -> {
            boolean over = ticket.getAutoCloseAt() != null && !ticket.getAutoCloseAt().isAfter(now);
            if (ticket.getCloseRemindAt() != null && !ticket.getCloseRemindAt().isAfter(now)) {
                // After a long stop of the server, nobody was asked yet. Then the client gets one more working day.
                remind(ticket, over ? deadlines.calendar().addWorkingDays(now, 1) : ticket.getAutoCloseAt());
            } else if (over) {
                close(ticket, now);
            }
        });
    }

    private void close(Ticket ticket, Instant now) {
        ticket.setStatus(TicketStatus.CLOSED);
        ticket.setWaitingSince(now);
        FinishService.close(ticket, CloseReason.AUTO, now);
        em.persist(new TicketEvent(ticket, TicketAction.CONFIRM_CLOSE, TicketStatus.SOLVED, TicketStatus.CLOSED, null, ActorRole.SYSTEM, FinishService.readers(ticket),
                "Closed it, because nobody answered in time", null, false, now));
        String title = "Closed by UIR: " + ticket.getTicketNo();
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(ticket.getReporter(), title, "Is it still not working? You can reopen it."));
        lines.add(new Line(ticket.getSupervisor(), title, ticket.getTitle()));
        if (ticket.getRoute() != TicketRoute.INTERNAL) {
            lines.add(new Line(ticket.getAnalyzer(), title, ticket.getTitle()));
        }
        notifier.tellAll(lines, NotificationType.STATUS_CHANGED, NotificationLevel.SMALL, ticket);
        live.ticketChanged(ticket.getTicketNo());
    }

    /** Without a new version and without a new "updated at": a reminder is no change, and must not disturb someone who has the ticket open. */
    private void remind(Ticket ticket, Instant closing) {
        jdbc.sql("UPDATE ticket SET close_remind_at = NULL, auto_close_at = ?, updated_at = updated_at WHERE id = ?")
                .params(LocalDateTime.ofInstant(closing, ZoneOffset.UTC), ticket.getId()).update();
        List<Line> lines = new ArrayList<>();
        if (ticket.getReporterFeedback() != ReporterFeedback.WORKS) {
            lines.add(new Line(ticket.getReporter(), "Does it work now? Please answer: " + ticket.getTicketNo(), "Without an answer, UIR closes the ticket."));
        }
        lines.add(new Line(ticket.getSupervisor(), "Please confirm and close: " + ticket.getTicketNo(), "Without an answer, UIR closes the ticket."));
        notifier.tellAll(lines, NotificationType.NEEDS_ME, NotificationLevel.IMPORTANT, ticket);
    }
}
