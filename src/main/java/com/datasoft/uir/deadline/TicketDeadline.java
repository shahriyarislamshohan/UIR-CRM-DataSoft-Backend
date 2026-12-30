package com.datasoft.uir.deadline;

import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.user.AppUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "ticket_deadline")
public class TicketDeadline {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ticket_id", nullable = false)
    private Ticket ticket;

    @Column(name = "cycle_no", nullable = false)
    private int cycleNo;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "priority", nullable = false)
    private Priority priority;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "clock_type", nullable = false)
    private ClockType clockType;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "remind_50_at", nullable = false)
    private Instant remind50At;

    @Column(name = "remind_75_at", nullable = false)
    private Instant remind75At;

    @Column(name = "due_at", nullable = false)
    private Instant dueAt;

    @Column(name = "sent_50_at")
    private Instant sent50At;

    @Column(name = "sent_75_at")
    private Instant sent75At;

    @Column(name = "breached_at")
    private Instant breachedAt;

    @Column(name = "escalate_at")
    private Instant escalateAt;

    @Column(name = "escalated_at")
    private Instant escalatedAt;

    @Column(name = "paused_at")
    private Instant pausedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "state", nullable = false)
    private DeadlineState state = DeadlineState.ACTIVE;

    @Column(name = "change_reason", length = 1000)
    private String changeReason;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    private AppUser createdBy;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public Long getId() {
        return id;
    }

    public Ticket getTicket() {
        return ticket;
    }

    public void setTicket(Ticket ticket) {
        this.ticket = ticket;
    }

    public int getCycleNo() {
        return cycleNo;
    }

    public void setCycleNo(int cycleNo) {
        this.cycleNo = cycleNo;
    }

    public Priority getPriority() {
        return priority;
    }

    public void setPriority(Priority priority) {
        this.priority = priority;
    }

    public ClockType getClockType() {
        return clockType;
    }

    public void setClockType(ClockType clockType) {
        this.clockType = clockType;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getRemind50At() {
        return remind50At;
    }

    public void setRemind50At(Instant remind50At) {
        this.remind50At = remind50At;
    }

    public Instant getRemind75At() {
        return remind75At;
    }

    public void setRemind75At(Instant remind75At) {
        this.remind75At = remind75At;
    }

    public Instant getDueAt() {
        return dueAt;
    }

    public void setDueAt(Instant dueAt) {
        this.dueAt = dueAt;
    }

    public Instant getSent50At() {
        return sent50At;
    }

    public void setSent50At(Instant sent50At) {
        this.sent50At = sent50At;
    }

    public Instant getSent75At() {
        return sent75At;
    }

    public void setSent75At(Instant sent75At) {
        this.sent75At = sent75At;
    }

    public Instant getBreachedAt() {
        return breachedAt;
    }

    public void setBreachedAt(Instant breachedAt) {
        this.breachedAt = breachedAt;
    }

    public Instant getEscalateAt() {
        return escalateAt;
    }

    public void setEscalateAt(Instant escalateAt) {
        this.escalateAt = escalateAt;
    }

    public Instant getEscalatedAt() {
        return escalatedAt;
    }

    public void setEscalatedAt(Instant escalatedAt) {
        this.escalatedAt = escalatedAt;
    }

    public Instant getPausedAt() {
        return pausedAt;
    }

    public void setPausedAt(Instant pausedAt) {
        this.pausedAt = pausedAt;
    }

    public DeadlineState getState() {
        return state;
    }

    public void setState(DeadlineState state) {
        this.state = state;
    }

    public String getChangeReason() {
        return changeReason;
    }

    public void setChangeReason(String changeReason) {
        this.changeReason = changeReason;
    }

    public AppUser getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(AppUser createdBy) {
        this.createdBy = createdBy;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public void setEndedAt(Instant endedAt) {
        this.endedAt = endedAt;
    }

    public long getVersion() {
        return version;
    }
}
