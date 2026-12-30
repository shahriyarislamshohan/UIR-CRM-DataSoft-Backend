package com.datasoft.uir.dispute;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TicketDisputeRepository extends JpaRepository<TicketDispute, Long> {

    /** A ticket has at most one dispute in its life (5.5). */
    @Query("SELECT d FROM TicketDispute d LEFT JOIN FETCH d.recheckPm LEFT JOIN FETCH d.proposedBy WHERE d.ticket.id = :ticketId")
    Optional<TicketDispute> ofTicket(long ticketId);

    @Query("SELECT d FROM TicketDispute d LEFT JOIN FETCH d.recheckPm WHERE d.ticket.id IN :ticketIds")
    List<TicketDispute> ofTickets(Collection<Long> ticketIds);
}
