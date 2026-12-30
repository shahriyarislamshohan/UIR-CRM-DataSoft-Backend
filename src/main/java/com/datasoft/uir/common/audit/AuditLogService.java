package com.datasoft.uir.common.audit;

import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditLogService {

    private final AuditLogRepository rows;
    private final Clock clock;

    public AuditLogService(AuditLogRepository rows, Clock clock) {
        this.rows = rows;
        this.clock = clock;
    }

    /** Must run inside the transaction of the change, so the change and its history are saved together or not at all. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AuditEntry entry) {
        rows.save(new AuditLog(entry.actorId(), entry.actorRole(), entry.clientId(), entry.action(), entry.entityType(),
                entry.entityId(), entry.detail(), entry.ipAddress(), clock.instant()));
    }
}
