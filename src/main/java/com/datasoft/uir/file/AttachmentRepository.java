package com.datasoft.uir.file;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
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

    @Query("SELECT COUNT(f) FROM Attachment f WHERE f.uploadedBy.id = :userId AND f.ownerType IS NULL AND f.uploadedAt > :after")
    long countWaiting(long userId, Instant after);
}
