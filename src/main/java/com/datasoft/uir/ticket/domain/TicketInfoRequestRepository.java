package com.datasoft.uir.ticket.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TicketInfoRequestRepository extends JpaRepository<TicketInfoRequest, Long> {

    /** The question that has no answer yet. The database allows only one for each kind. */
    @Query("SELECT q FROM TicketInfoRequest q WHERE q.ticket.id = :ticketId AND q.kind = :kind AND q.answeredAt IS NULL")
    Optional<TicketInfoRequest> open(long ticketId, InfoRequestKind kind);

    @Query("SELECT q FROM TicketInfoRequest q WHERE q.ticket.id = :ticketId ORDER BY q.id")
    List<TicketInfoRequest> ofTicket(long ticketId);
}
