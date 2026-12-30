package com.datasoft.uir.chat;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/** No delete methods on purpose. */
public interface ChatMessageRevisionRepository extends Repository<ChatMessageRevision, Long> {

    ChatMessageRevision save(ChatMessageRevision row);

    Optional<ChatMessageRevision> findById(Long id);

    Page<ChatMessageRevision> findAll(Pageable page);
}
