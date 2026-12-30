package com.datasoft.uir.dispute;

import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketReturn;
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
@Table(name = "ticket_dispute")
public class TicketDispute {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ticket_id", nullable = false)
    private Ticket ticket;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_id", nullable = false)
    private TicketReturn ticketReturn;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "stage", nullable = false)
    private DisputeStage stage;

    @Column(name = "continue_work", nullable = false)
    private boolean continueWork;

    @Column(name = "client_reason", nullable = false, columnDefinition = "TEXT")
    private String clientReason;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "opened_by", nullable = false)
    private AppUser openedBy;

    @Column(name = "opened_at", nullable = false)
    private Instant openedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recheck_pm_id")
    private AppUser recheckPm;

    @Column(name = "pm_opinion", columnDefinition = "TEXT")
    private String pmOpinion;

    @Column(name = "pm_opinion_at")
    private Instant pmOpinionAt;

    @Column(name = "recheck_note", columnDefinition = "TEXT")
    private String recheckNote;

    @Column(name = "rechecked_at")
    private Instant recheckedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "proposed_owner")
    private ProblemOwner proposedOwner;

    @Column(name = "proposed_note", columnDefinition = "TEXT")
    private String proposedNote;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_by")
    private AppUser proposedBy;

    @Column(name = "proposed_at")
    private Instant proposedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "final_owner")
    private ProblemOwner finalOwner;

    @Column(name = "final_note", columnDefinition = "TEXT")
    private String finalNote;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resolved_by")
    private AppUser resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "pm_asked_at")
    private Instant pmAskedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "pm_opinion_owner")
    private ProblemOwner pmOpinionOwner;

    public Long getId() {
        return id;
    }

    public Ticket getTicket() {
        return ticket;
    }

    public void setTicket(Ticket ticket) {
        this.ticket = ticket;
    }

    public TicketReturn getTicketReturn() {
        return ticketReturn;
    }

    public void setTicketReturn(TicketReturn ticketReturn) {
        this.ticketReturn = ticketReturn;
    }

    public DisputeStage getStage() {
        return stage;
    }

    public void setStage(DisputeStage stage) {
        this.stage = stage;
    }

    public boolean isContinueWork() {
        return continueWork;
    }

    public void setContinueWork(boolean continueWork) {
        this.continueWork = continueWork;
    }

    public String getClientReason() {
        return clientReason;
    }

    public void setClientReason(String clientReason) {
        this.clientReason = clientReason;
    }

    public AppUser getOpenedBy() {
        return openedBy;
    }

    public void setOpenedBy(AppUser openedBy) {
        this.openedBy = openedBy;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public void setOpenedAt(Instant openedAt) {
        this.openedAt = openedAt;
    }

    public AppUser getRecheckPm() {
        return recheckPm;
    }

    public void setRecheckPm(AppUser recheckPm) {
        this.recheckPm = recheckPm;
    }

    public String getPmOpinion() {
        return pmOpinion;
    }

    public void setPmOpinion(String pmOpinion) {
        this.pmOpinion = pmOpinion;
    }

    public Instant getPmOpinionAt() {
        return pmOpinionAt;
    }

    public void setPmOpinionAt(Instant pmOpinionAt) {
        this.pmOpinionAt = pmOpinionAt;
    }

    public String getRecheckNote() {
        return recheckNote;
    }

    public void setRecheckNote(String recheckNote) {
        this.recheckNote = recheckNote;
    }

    public Instant getRecheckedAt() {
        return recheckedAt;
    }

    public void setRecheckedAt(Instant recheckedAt) {
        this.recheckedAt = recheckedAt;
    }

    public ProblemOwner getProposedOwner() {
        return proposedOwner;
    }

    public void setProposedOwner(ProblemOwner proposedOwner) {
        this.proposedOwner = proposedOwner;
    }

    public String getProposedNote() {
        return proposedNote;
    }

    public void setProposedNote(String proposedNote) {
        this.proposedNote = proposedNote;
    }

    public AppUser getProposedBy() {
        return proposedBy;
    }

    public void setProposedBy(AppUser proposedBy) {
        this.proposedBy = proposedBy;
    }

    public Instant getProposedAt() {
        return proposedAt;
    }

    public void setProposedAt(Instant proposedAt) {
        this.proposedAt = proposedAt;
    }

    public ProblemOwner getFinalOwner() {
        return finalOwner;
    }

    public void setFinalOwner(ProblemOwner finalOwner) {
        this.finalOwner = finalOwner;
    }

    public String getFinalNote() {
        return finalNote;
    }

    public void setFinalNote(String finalNote) {
        this.finalNote = finalNote;
    }

    public AppUser getResolvedBy() {
        return resolvedBy;
    }

    public void setResolvedBy(AppUser resolvedBy) {
        this.resolvedBy = resolvedBy;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public void setResolvedAt(Instant resolvedAt) {
        this.resolvedAt = resolvedAt;
    }

    public long getVersion() {
        return version;
    }

    public Instant getPmAskedAt() {
        return pmAskedAt;
    }

    public void setPmAskedAt(Instant pmAskedAt) {
        this.pmAskedAt = pmAskedAt;
    }

    public ProblemOwner getPmOpinionOwner() {
        return pmOpinionOwner;
    }

    public void setPmOpinionOwner(ProblemOwner pmOpinionOwner) {
        this.pmOpinionOwner = pmOpinionOwner;
    }
}
