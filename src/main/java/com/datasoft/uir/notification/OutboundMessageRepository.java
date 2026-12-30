package com.datasoft.uir.notification;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OutboundMessageRepository extends JpaRepository<OutboundMessage, Long> {

    /** Login codes and links first: someone waits for them. For a SENDING row, next_attempt_at is the time when UIR stops waiting for the answer. */
    @Query(nativeQuery = true, value = """
            SELECT id FROM outbound_message
            WHERE state IN ('PENDING', 'SENDING') AND next_attempt_at <= :now
            ORDER BY template = 'NOTIFICATION', next_attempt_at LIMIT 20 FOR UPDATE SKIP LOCKED""")
    List<Long> lockDue(Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM OutboundMessage m WHERE m.id = :id")
    Optional<OutboundMessage> lockById(long id);
}
