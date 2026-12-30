package com.datasoft.uir.ticket.domain;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TicketReturnRepository extends JpaRepository<TicketReturn, Long> {

    @Query("SELECT r FROM TicketReturn r WHERE r.ticket.id = :ticketId ORDER BY r.id DESC LIMIT 1")
    Optional<TicketReturn> newest(long ticketId);
}
