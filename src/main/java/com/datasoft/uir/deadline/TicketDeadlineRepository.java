package com.datasoft.uir.deadline;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface TicketDeadlineRepository extends JpaRepository<TicketDeadline, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM TicketDeadline d WHERE d.ticket.id = :ticketId AND d.state = 'ACTIVE'")
    Optional<TicketDeadline> lockActive(long ticketId);

    @Query("SELECT d FROM TicketDeadline d WHERE d.ticket.id IN :ticketIds AND d.state = 'ACTIVE'")
    List<TicketDeadline> active(Collection<Long> ticketIds);

    /** The older dates of this ticket, the newest first. */
    @Query("SELECT d FROM TicketDeadline d WHERE d.ticket.id = :ticketId AND d.cycleNo < :cycleNo ORDER BY d.cycleNo DESC")
    List<TicketDeadline> before(long ticketId, int cycleNo);

    /** Tickets whose deadline needs a reminder. Nothing is due while the clock is stopped. */
    @Query(nativeQuery = true, value = """
            SELECT ticket_id FROM ticket_deadline
            WHERE state = 'ACTIVE' AND paused_at IS NULL AND ticket_id > :after
              AND ((sent_50_at IS NULL AND remind_50_at <= :now) OR (sent_75_at IS NULL AND remind_75_at <= :now)
                   OR (breached_at IS NULL AND due_at < :now) OR (escalated_at IS NULL AND escalate_at <= :now))
            ORDER BY ticket_id LIMIT :most""")
    List<Long> ticketsWithWork(Instant now, long after, int most);

    @Query("SELECT COALESCE(MAX(d.cycleNo), 0) FROM TicketDeadline d WHERE d.ticket.id = :ticketId")
    int lastCycle(long ticketId);
}
