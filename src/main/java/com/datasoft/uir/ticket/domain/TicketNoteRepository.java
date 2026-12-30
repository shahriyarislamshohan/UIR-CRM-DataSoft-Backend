package com.datasoft.uir.ticket.domain;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TicketNoteRepository extends JpaRepository<TicketNote, Long> {

    @Query("SELECT n FROM TicketNote n JOIN FETCH n.author WHERE n.ticket.id = :ticketId AND n.visibility IN :kinds ORDER BY n.id DESC")
    List<TicketNote> ofTicket(long ticketId, Collection<Visibility> kinds);
}
