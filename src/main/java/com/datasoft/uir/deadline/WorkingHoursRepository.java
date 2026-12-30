package com.datasoft.uir.deadline;

import jakarta.persistence.LockModeType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface WorkingHoursRepository extends JpaRepository<WorkingHours, Integer> {

    /** The times to solve depend on the working hours, so changes of both wait for each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT h FROM WorkingHours h ORDER BY h.dayOfWeek")
    List<WorkingHours> lockAll();
}
