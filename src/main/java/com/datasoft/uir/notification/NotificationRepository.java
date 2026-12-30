package com.datasoft.uir.notification;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    @Query("SELECT n FROM Notification n LEFT JOIN FETCH n.ticket WHERE n.user.id = :userId ORDER BY n.updatedAt DESC, n.id DESC LIMIT :most")
    List<Notification> newest(long userId, int most);

    @Query("""
            SELECT n FROM Notification n LEFT JOIN FETCH n.ticket, Notification last
            WHERE n.user.id = :userId AND last.id = :beforeId AND last.user.id = :userId
              AND (n.updatedAt < last.updatedAt OR (n.updatedAt = last.updatedAt AND n.id < last.id))
            ORDER BY n.updatedAt DESC, n.id DESC LIMIT :most""")
    List<Notification> olderThan(long userId, long beforeId, int most);

    @Query("SELECT COUNT(n) FROM Notification n WHERE n.user.id = :userId AND n.readAt IS NULL")
    int countUnread(long userId);

    boolean existsByIdAndUserId(long id, long userId);

    @Modifying
    @Query("UPDATE Notification n SET n.readAt = :now, n.nextActionAt = NULL WHERE n.id = :id AND n.user.id = :userId AND n.readAt IS NULL")
    void markRead(long id, long userId, Instant now);

    @Modifying
    @Query("UPDATE Notification n SET n.readAt = :now, n.nextActionAt = NULL WHERE n.user.id = :userId AND n.readAt IS NULL AND n.updatedAt <= :until")
    void markAllRead(long userId, Instant until, Instant now);

    @Modifying
    @Query("""
            UPDATE Notification n SET n.readAt = :now, n.nextActionAt = NULL
            WHERE n.user.id = :userId AND n.readAt IS NULL AND n.type <> 'CHAT_MESSAGE' AND n.ticket.id IN (SELECT t.id FROM Ticket t WHERE t.ticketNo = :ticketNo)""")
    void markTicketRead(long userId, String ticketNo, Instant now);

    @Modifying
    @Query("UPDATE Notification n SET n.readAt = :now WHERE n.user.id = :userId AND n.readAt IS NULL AND n.groupKey = :groupKey")
    void markGroupRead(long userId, String groupKey, Instant now);

    /** Messages of one chat become one unread line (10.2). MySQL sets the values from left to right, so the title comes first. */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO notification (user_id, type, level, ticket_id, title, body, group_key, created_at, updated_at)
            VALUES (:userId, 'CHAT_MESSAGE', 'SMALL', :ticketId, CONCAT('New message in ', :ticketNo), :body, :groupKey, :now, :now)
            ON DUPLICATE KEY UPDATE title = CONCAT(group_count + 1, ' new messages in ', :ticketNo), group_count = group_count + 1, updated_at = :now""")
    void addChatMessage(long userId, long ticketId, String ticketNo, String body, String groupKey, Instant now);

    /** Critical lines that nobody opened in time. */
    @Query(nativeQuery = true, value = "SELECT id FROM notification WHERE next_action_at <= :now AND id > :after ORDER BY id LIMIT :most")
    List<Long> unopened(Instant now, long after, int most);

    @Query(nativeQuery = true, value = "SELECT * FROM notification WHERE id = :id AND read_at IS NULL AND next_action_at <= :now FOR UPDATE SKIP LOCKED")
    Optional<Notification> lockUnopened(long id, Instant now);
}
