package com.datasoft.uir.chat;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ChatReadStateRepository extends JpaRepository<ChatReadState, ChatReadState.Id> {

    /** Never goes back: an older request that comes late changes nothing. */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO chat_read_state (ticket_id, channel, user_id, last_read_message_id, updated_at) VALUES (:ticketId, :channel, :userId, :messageId, :now)
            ON DUPLICATE KEY UPDATE last_read_message_id = GREATEST(last_read_message_id, :messageId), updated_at = :now""")
    void markRead(long ticketId, String channel, long userId, long messageId, Instant now);
}
