package com.datasoft.uir.common.audit;

import com.datasoft.uir.auth.CurrentUser;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Must run inside the transaction of the change, so the change and its history are saved together or not at all. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class AuditLogService {

    private final AuditLogRepository rows;
    private final Clock clock;

    public AuditLogService(AuditLogRepository rows, Clock clock) {
        this.rows = rows;
        this.clock = clock;
    }

    public void record(AuditEntry entry) {
        rows.save(new AuditLog(entry.actorId(), entry.actorRole(), entry.clientId(), entry.action(), entry.entityType(),
                entry.entityId(), entry.detail(), entry.ipAddress(), clock.instant()));
    }

    /** For a change by the logged in person. The address comes from the request. */
    public void record(CurrentUser me, Long clientId, String action, String entityType, Object entityId, Map<String, Object> detail) {
        String ip = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request
                ? request.getRequest().getRemoteAddr() : null;
        record(new AuditEntry(me.id(), me.role(), clientId, action, entityType, entityId.toString(), detail, ip));
    }

    /** Saves only the values that are different. Without a difference, nothing is saved. */
    public void recordChange(CurrentUser me, Long clientId, String action, String entityType, Object entityId, Map<String, Object> before,
            Map<String, Object> after) {
        Map<String, Object> changes = new LinkedHashMap<>();
        after.forEach((name, value) -> {
            if (!Objects.equals(before.get(name), value)) {
                // Not Map.of: a value can be null.
                Map<String, Object> change = new LinkedHashMap<>();
                change.put("old", before.get(name));
                change.put("new", value);
                changes.put(name, change);
            }
        });
        if (!changes.isEmpty()) {
            record(me, clientId, action, entityType, entityId, changes);
        }
    }
}
