package com.datasoft.uir.deadline;

import com.datasoft.uir.ticket.domain.Priority;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "sla_policy")
public class SlaPolicy {

    @Id
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "priority")
    private Priority priority;

    @Column(name = "target_minutes")
    private Integer targetMinutes;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "clock_type", nullable = false)
    private ClockType clockType;

    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    @Column(name = "entered_value")
    private Integer enteredValue;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "entered_unit")
    private DeadlineUnit enteredUnit;

    public Priority getPriority() {
        return priority;
    }

    public void setPriority(Priority priority) {
        this.priority = priority;
    }

    public Integer getTargetMinutes() {
        return targetMinutes;
    }

    public void setTargetMinutes(Integer targetMinutes) {
        this.targetMinutes = targetMinutes;
    }

    public ClockType getClockType() {
        return clockType;
    }

    public void setClockType(ClockType clockType) {
        this.clockType = clockType;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Integer getEnteredValue() {
        return enteredValue;
    }

    public void setEnteredValue(Integer enteredValue) {
        this.enteredValue = enteredValue;
    }

    public DeadlineUnit getEnteredUnit() {
        return enteredUnit;
    }

    public void setEnteredUnit(DeadlineUnit enteredUnit) {
        this.enteredUnit = enteredUnit;
    }
}
