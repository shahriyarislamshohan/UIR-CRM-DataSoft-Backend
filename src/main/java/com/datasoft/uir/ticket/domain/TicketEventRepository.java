package com.datasoft.uir.ticket.domain;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/** No delete methods on purpose. */
public interface TicketEventRepository extends Repository<TicketEvent, Long> {

    TicketEvent save(TicketEvent row);

    Optional<TicketEvent> findById(Long id);

    Page<TicketEvent> findAll(Pageable page);
}
