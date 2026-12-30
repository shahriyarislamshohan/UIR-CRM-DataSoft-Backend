package com.datasoft.uir.ticket.domain;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketNoteRepository extends JpaRepository<TicketNote, Long> {
}
