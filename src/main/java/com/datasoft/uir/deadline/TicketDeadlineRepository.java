package com.datasoft.uir.deadline;

import jakarta.persistence.LockModeType;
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

    @Query("SELECT COALESCE(MAX(d.cycleNo), 0) FROM TicketDeadline d WHERE d.ticket.id = :ticketId")
    int lastCycle(long ticketId);
}
