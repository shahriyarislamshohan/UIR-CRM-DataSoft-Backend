package com.datasoft.uir.file;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    @Query("SELECT f FROM Attachment f WHERE f.ticket.id = :ticketId AND f.ownerType IN :owners ORDER BY f.id")
    List<Attachment> ofTicket(long ticketId, Collection<AttachmentOwner> owners);

    @Query("SELECT f FROM Attachment f WHERE f.id IN :ids AND f.uploadedBy.id = :userId AND f.ownerType IS NULL ORDER BY f.id")
    List<Attachment> waiting(Collection<Long> ids, long userId);

    /** Locked and read again, so one file never goes to two tickets at the same moment. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM Attachment f WHERE f.id IN :ids AND f.uploadedBy.id = :userId AND f.ownerType IS NULL ORDER BY f.id")
    List<Attachment> lockWaiting(Collection<Long> ids, long userId);

    @Query("SELECT f FROM Attachment f WHERE f.message.id IN :messageIds ORDER BY f.id")
    List<Attachment> ofMessages(Collection<Long> messageIds);

    /** Not sent within the time, and not in a draft of the person. */
    @Query(nativeQuery = true, value = """
            SELECT a.id FROM attachment a
            WHERE a.owner_type IS NULL AND a.uploaded_at < :before AND a.id > :after
              AND NOT EXISTS (SELECT 1 FROM ticket_draft d WHERE d.owner_id = a.uploaded_by AND JSON_CONTAINS(d.form_data, CAST(a.id AS JSON), '$.fileIds'))
            ORDER BY a.id LIMIT :most""")
    List<Long> unused(Instant before, long after, int most);

    /** Checks it again. Someone could use the file, or save a draft with it, at the same moment. */
    @Query(nativeQuery = true, value = """
            SELECT a.* FROM attachment a
            WHERE a.id = :id AND a.owner_type IS NULL AND a.uploaded_at < :before
              AND NOT EXISTS (SELECT 1 FROM ticket_draft d WHERE d.owner_id = a.uploaded_by AND JSON_CONTAINS(d.form_data, CAST(a.id AS JSON), '$.fileIds'))
            FOR UPDATE SKIP LOCKED""")
    Optional<Attachment> lockUnused(long id, Instant before);

    @Query("SELECT COUNT(f) FROM Attachment f WHERE f.uploadedBy.id = :userId AND f.ownerType IS NULL AND f.uploadedAt > :after")
    long countWaiting(long userId, Instant after);
}
