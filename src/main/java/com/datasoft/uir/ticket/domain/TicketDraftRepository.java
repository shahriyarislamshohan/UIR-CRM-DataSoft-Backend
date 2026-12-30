package com.datasoft.uir.ticket.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketDraftRepository extends JpaRepository<TicketDraft, Long> {

    Page<TicketDraft> findByOwnerId(long ownerId, Pageable paging);

    long countByOwnerId(long ownerId);
}
