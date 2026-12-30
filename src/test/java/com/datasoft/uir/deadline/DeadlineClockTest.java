package com.datasoft.uir.deadline;

import static org.assertj.core.api.Assertions.assertThat;

import com.datasoft.uir.IntegrationTest;
import com.datasoft.uir.TestData;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/** Stopping and starting the clock (6.3). All times are in Dhaka. */
@Transactional
class DeadlineClockTest extends IntegrationTest {

    @Autowired
    DeadlineService deadlines;
    @Autowired
    EntityManager em;

    private static Instant at(String time) {
        return LocalDateTime.parse(time).atZone(ZoneId.of("Asia/Dhaka")).toInstant();
    }

    private Ticket ticket() {
        return new TestData(em).ticket();
    }

    private TicketDeadline start(Ticket ticket, Priority priority, String now) {
        return deadlines.start(ticket, priority, null, ticket.getSupervisor(), at(now), null);
    }

    @Test
    void example10TheDeadlineMovesByTheTimeThatWasLeft() {
        Ticket ticket = ticket();
        TicketDeadline row = start(ticket, Priority.HIGH, "2026-12-30T15:00");
        assertThat(row.getDueAt()).isEqualTo(at("2026-12-31T15:00"));

        deadlines.pause(ticket, at("2026-12-30T17:00"));
        // The clock stands still, so it is not late, however long it takes.
        assertThat(DeadlineService.lateAt(row, at("2027-01-02T10:00"))).isFalse();
        deadlines.resume(ticket, at("2027-01-03T10:00"));

        assertThat(row.getDueAt()).isEqualTo(at("2027-01-03T17:00"));
        assertThat(ticket.getDueAt()).isEqualTo(row.getDueAt());
        // 50% was 150 working minutes away, 75% was 285.
        assertThat(row.getRemind50At()).isEqualTo(at("2027-01-03T12:30"));
        assertThat(row.getRemind75At()).isEqualTo(at("2027-01-03T14:45"));
        assertThat(row.getPausedAt()).isNull();
    }

    @Test
    void theCalendarClockCountsDayAndNight() {
        Ticket ticket = ticket();
        TicketDeadline row = start(ticket, Priority.CRITICAL, "2026-12-31T17:30");
        deadlines.pause(ticket, at("2026-12-31T18:45"));
        deadlines.resume(ticket, at("2027-01-01T03:00"));
        assertThat(row.getDueAt()).isEqualTo(at("2027-01-01T03:45"));
        // The first half was over before the clock stopped, so this reminder does not move.
        assertThat(row.getRemind50At()).isEqualTo(at("2026-12-31T18:30"));
    }

    @Test
    void whenItWasLateAlreadyOnlyTheLastWarningMoves() {
        Ticket ticket = ticket();
        TicketDeadline row = start(ticket, Priority.CRITICAL, "2026-12-30T10:00");
        row.setEscalateAt(at("2026-12-30T16:00"));
        deadlines.pause(ticket, at("2026-12-30T13:00"));
        deadlines.resume(ticket, at("2026-12-30T15:00"));
        assertThat(row.getDueAt()).isEqualTo(at("2026-12-30T12:00"));
        assertThat(DeadlineService.lateAt(row, at("2026-12-30T15:00"))).isTrue();
        assertThat(row.getEscalateAt()).isEqualTo(at("2026-12-30T18:00"));
    }

    /** Four working hours are four working hours, also for a critical ticket (D10). */
    @Test
    void theLastWarningOfACriticalTicketCountsOnlyWorkingTime() {
        Ticket ticket = ticket();
        TicketDeadline row = start(ticket, Priority.CRITICAL, "2026-12-31T15:00");
        row.setEscalateAt(at("2027-01-03T12:00"));
        deadlines.pause(ticket, at("2026-12-31T17:30"));
        deadlines.resume(ticket, at("2027-01-03T09:00"));
        assertThat(row.getEscalateAt()).isEqualTo(at("2027-01-03T12:30"));
    }

    @Test
    void aDateOutsideTheWorkingHoursNeverComesEarlier() {
        Ticket ticket = ticket();
        TicketDeadline row = deadlines.start(ticket, Priority.HIGH, at("2026-12-30T22:00"), ticket.getSupervisor(), at("2026-12-30T17:00"), null);
        deadlines.pause(ticket, at("2026-12-30T18:30"));
        deadlines.resume(ticket, at("2026-12-30T19:00"));
        assertThat(row.getDueAt()).isEqualTo(at("2026-12-30T22:00"));
    }
}
