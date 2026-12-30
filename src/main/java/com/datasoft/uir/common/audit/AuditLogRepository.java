package com.datasoft.uir.common.audit;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/** No delete methods on purpose. */
public interface AuditLogRepository extends Repository<AuditLog, Long> {

    AuditLog save(AuditLog row);

    Optional<AuditLog> findById(Long id);

    Page<AuditLog> findAll(Pageable page);
}
