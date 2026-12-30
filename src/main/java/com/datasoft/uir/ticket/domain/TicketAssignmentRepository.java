package com.datasoft.uir.ticket.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TicketAssignmentRepository extends JpaRepository<TicketAssignment, Long> {

    @Query("SELECT a FROM TicketAssignment a JOIN FETCH a.developer WHERE a.ticket.id = :ticketId AND a.endedAt IS NULL ORDER BY a.id")
    List<TicketAssignment> active(long ticketId);
}
