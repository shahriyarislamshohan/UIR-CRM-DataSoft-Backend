package com.datasoft.uir.ticket.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface TicketRepository extends JpaRepository<Ticket, Long> {

    Optional<Ticket> findByTicketNo(String ticketNo);

    /** Every change of a ticket starts with this, so two changes never run at the same time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Ticket t WHERE t.ticketNo = :ticketNo")
    Optional<Ticket> lockByNo(String ticketNo);

    /** For the jobs. Empty when an action or another run has it at the moment. */
    @Query(nativeQuery = true, value = "SELECT * FROM ticket WHERE id = :id FOR UPDATE SKIP LOCKED")
    Optional<Ticket> lockIfFree(long id);

    /** Solved tickets whose reminder or closing is due. */
    @Query(nativeQuery = true, value = """
            SELECT id FROM ticket WHERE status = 'SOLVED' AND id > :after AND (close_remind_at <= :now OR auto_close_at <= :now) ORDER BY id LIMIT :most""")
    List<Long> toRemindOrClose(Instant now, long after, int most);

    /** Tickets that wait for the supervisor. While the Root User owes an answer, there is nothing to check. */
    @Query(nativeQuery = true, value = """
            SELECT t.id FROM ticket t
            WHERE t.status IN ('NEW', 'IN_REVIEW') AND t.idle_reminded_at IS NULL AND t.waiting_since <= :since AND t.id > :after
              AND NOT EXISTS (SELECT 1 FROM ticket_info_request q WHERE q.ticket_id = t.id AND q.kind = 'REPORTER' AND q.answered_at IS NULL)
            ORDER BY t.id LIMIT :most""")
    List<Long> uncheckedSince(Instant since, long after, int most);
}
