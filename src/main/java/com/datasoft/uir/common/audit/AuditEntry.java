package com.datasoft.uir.common.audit;

import com.datasoft.uir.user.Role;
import java.util.Map;

/**
 * One line of the admin history.
 *
 * @param actorId   null when UIR did it by itself
 * @param clientId  the company it is about, or null
 * @param detail    old and new values. Never passwords, codes or tokens
 * @param ipAddress null for jobs
 */
public record AuditEntry(Long actorId, Role actorRole, Long clientId, String action, String entityType, String entityId,
        Map<String, Object> detail, String ipAddress) {
}
