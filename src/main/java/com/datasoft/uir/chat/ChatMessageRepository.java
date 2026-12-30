package com.datasoft.uir.chat;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    @Query("SELECT m FROM ChatMessage m JOIN FETCH m.sender WHERE m.ticket.id = :ticketId AND m.channel = :channel ORDER BY m.id DESC LIMIT :most")
    List<ChatMessage> newest(long ticketId, ChatChannel channel, int most);

    @Query("SELECT m FROM ChatMessage m JOIN FETCH m.sender WHERE m.ticket.id = :ticketId AND m.channel = :channel AND m.id < :beforeId ORDER BY m.id DESC LIMIT :most")
    List<ChatMessage> olderThan(long ticketId, ChatChannel channel, long beforeId, int most);

    @Query("SELECT m FROM ChatMessage m WHERE m.sender.id = :senderId AND m.clientMsgId = :clientMsgId")
    Optional<ChatMessage> bySender(long senderId, String clientMsgId);

    @Query("SELECT COUNT(m) > 0 FROM ChatMessage m WHERE m.id = :id AND m.ticket.id = :ticketId AND m.channel = :channel")
    boolean isIn(long id, long ticketId, ChatChannel channel);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM ChatMessage m WHERE m.id = :id")
    Optional<ChatMessage> lockById(long id);
}
