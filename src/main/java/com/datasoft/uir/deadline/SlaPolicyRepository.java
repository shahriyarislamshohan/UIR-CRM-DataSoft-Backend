package com.datasoft.uir.deadline;

import com.datasoft.uir.ticket.domain.Priority;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SlaPolicyRepository extends JpaRepository<SlaPolicy, Priority> {
}
