package com.datasoft.uir.ticket.domain;

import java.util.Collection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TicketEventRepository extends JpaRepository<TicketEvent, Long> {

    @Query(value = "SELECT e FROM TicketEvent e LEFT JOIN FETCH e.actor WHERE e.ticket.id = :ticketId AND e.visibility IN :kinds ORDER BY e.id DESC",
            countQuery = "SELECT COUNT(e) FROM TicketEvent e WHERE e.ticket.id = :ticketId AND e.visibility IN :kinds")
    Page<TicketEvent> ofTicket(long ticketId, Collection<Visibility> kinds, Pageable paging);
}
