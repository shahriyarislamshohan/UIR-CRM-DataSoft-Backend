package com.datasoft.uir.ticket.domain;

import com.datasoft.uir.client.Client;
import com.datasoft.uir.client.ClientProduct;
import com.datasoft.uir.team.ProjectTeam;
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
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "ticket")
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "ticket_no", nullable = false, length = 20)
    private String ticketNo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "client_id", nullable = false)
    private Client client;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "client_product_id", nullable = false)
    private ClientProduct clientProduct;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "reported_urgency", nullable = false)
    private Priority reportedUrgency;

    @Column(name = "issue_started_at")
    private Instant issueStartedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false)
    private TicketStatus status;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status_before_wait")
    private TicketStatus statusBeforeWait;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "route", nullable = false)
    private TicketRoute route = TicketRoute.INTERNAL;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reporter_id", nullable = false)
    private AppUser reporter;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "supervisor_id", nullable = false)
    private AppUser supervisor;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "internal_solver_id")
    private AppUser internalSolver;

    @Column(name = "internal_started_at")
    private Instant internalStartedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "analyzer_id")
    private AppUser analyzer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id")
    private ProjectTeam team;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pm_id")
    private AppUser pm;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "general_admin_id")
    private AppUser generalAdmin;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "priority")
    private Priority priority;

    @Column(name = "due_at")
    private Instant dueAt;

    @Column(name = "datasoft_summary", columnDefinition = "TEXT")
    private String datasoftSummary;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "hold_reason_code")
    private HoldReason holdReasonCode;

    @Column(name = "pm_check_pending", nullable = false)
    private boolean pmCheckPending;

    @Column(name = "solution_note", columnDefinition = "TEXT")
    private String solutionNote;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "reporter_feedback")
    private ReporterFeedback reporterFeedback;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "close_reason")
    private CloseReason closeReason;

    @Column(name = "reopen_count", nullable = false)
    private int reopenCount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_ticket_id")
    private Ticket linkedTicket;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "sent_to_datasoft_at")
    private Instant sentToDatasoftAt;

    @Column(name = "solved_at")
    private Instant solvedAt;

    @Column(name = "close_remind_at")
    private Instant closeRemindAt;

    @Column(name = "auto_close_at")
    private Instant autoCloseAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "waiting_since", nullable = false)
    private Instant waitingSince;

    @Column(name = "idle_reminded_at")
    private Instant idleRemindedAt;

    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "hold_reason_text", length = 500)
    private String holdReasonText;

    public Long getId() {
        return id;
    }

    public String getTicketNo() {
        return ticketNo;
    }

    public void setTicketNo(String ticketNo) {
        this.ticketNo = ticketNo;
    }

    public Client getClient() {
        return client;
    }

    public void setClient(Client client) {
        this.client = client;
    }

    public ClientProduct getClientProduct() {
        return clientProduct;
    }

    public void setClientProduct(ClientProduct clientProduct) {
        this.clientProduct = clientProduct;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Priority getReportedUrgency() {
        return reportedUrgency;
    }

    public void setReportedUrgency(Priority reportedUrgency) {
        this.reportedUrgency = reportedUrgency;
    }

    public Instant getIssueStartedAt() {
        return issueStartedAt;
    }

    public void setIssueStartedAt(Instant issueStartedAt) {
        this.issueStartedAt = issueStartedAt;
    }

    public TicketStatus getStatus() {
        return status;
    }

    public void setStatus(TicketStatus status) {
        this.status = status;
    }

    public TicketStatus getStatusBeforeWait() {
        return statusBeforeWait;
    }

    public void setStatusBeforeWait(TicketStatus statusBeforeWait) {
        this.statusBeforeWait = statusBeforeWait;
    }

    public TicketRoute getRoute() {
        return route;
    }

    public void setRoute(TicketRoute route) {
        this.route = route;
    }

    public AppUser getReporter() {
        return reporter;
    }

    public void setReporter(AppUser reporter) {
        this.reporter = reporter;
    }

    public AppUser getSupervisor() {
        return supervisor;
    }

    public void setSupervisor(AppUser supervisor) {
        this.supervisor = supervisor;
    }

    public AppUser getInternalSolver() {
        return internalSolver;
    }

    public void setInternalSolver(AppUser internalSolver) {
        this.internalSolver = internalSolver;
    }

    public Instant getInternalStartedAt() {
        return internalStartedAt;
    }

    public void setInternalStartedAt(Instant internalStartedAt) {
        this.internalStartedAt = internalStartedAt;
    }

    public AppUser getAnalyzer() {
        return analyzer;
    }

    public void setAnalyzer(AppUser analyzer) {
        this.analyzer = analyzer;
    }

    public ProjectTeam getTeam() {
        return team;
    }

    public void setTeam(ProjectTeam team) {
        this.team = team;
    }

    public AppUser getPm() {
        return pm;
    }

    public void setPm(AppUser pm) {
        this.pm = pm;
    }

    public AppUser getGeneralAdmin() {
        return generalAdmin;
    }

    public void setGeneralAdmin(AppUser generalAdmin) {
        this.generalAdmin = generalAdmin;
    }

    public Priority getPriority() {
        return priority;
    }

    public void setPriority(Priority priority) {
        this.priority = priority;
    }

    public Instant getDueAt() {
        return dueAt;
    }

    public void setDueAt(Instant dueAt) {
        this.dueAt = dueAt;
    }

    public String getDatasoftSummary() {
        return datasoftSummary;
    }

    public void setDatasoftSummary(String datasoftSummary) {
        this.datasoftSummary = datasoftSummary;
    }

    public HoldReason getHoldReasonCode() {
        return holdReasonCode;
    }

    public void setHoldReasonCode(HoldReason holdReasonCode) {
        this.holdReasonCode = holdReasonCode;
    }

    public boolean isPmCheckPending() {
        return pmCheckPending;
    }

    public void setPmCheckPending(boolean pmCheckPending) {
        this.pmCheckPending = pmCheckPending;
    }

    public String getSolutionNote() {
        return solutionNote;
    }

    public void setSolutionNote(String solutionNote) {
        this.solutionNote = solutionNote;
    }

    public ReporterFeedback getReporterFeedback() {
        return reporterFeedback;
    }

    public void setReporterFeedback(ReporterFeedback reporterFeedback) {
        this.reporterFeedback = reporterFeedback;
    }

    public CloseReason getCloseReason() {
        return closeReason;
    }

    public void setCloseReason(CloseReason closeReason) {
        this.closeReason = closeReason;
    }

    public int getReopenCount() {
        return reopenCount;
    }

    public void setReopenCount(int reopenCount) {
        this.reopenCount = reopenCount;
    }

    public Ticket getLinkedTicket() {
        return linkedTicket;
    }

    public void setLinkedTicket(Ticket linkedTicket) {
        this.linkedTicket = linkedTicket;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(Instant reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public Instant getSentToDatasoftAt() {
        return sentToDatasoftAt;
    }

    public void setSentToDatasoftAt(Instant sentToDatasoftAt) {
        this.sentToDatasoftAt = sentToDatasoftAt;
    }

    public Instant getSolvedAt() {
        return solvedAt;
    }

    public void setSolvedAt(Instant solvedAt) {
        this.solvedAt = solvedAt;
    }

    public Instant getCloseRemindAt() {
        return closeRemindAt;
    }

    public void setCloseRemindAt(Instant closeRemindAt) {
        this.closeRemindAt = closeRemindAt;
    }

    public Instant getAutoCloseAt() {
        return autoCloseAt;
    }

    public void setAutoCloseAt(Instant autoCloseAt) {
        this.autoCloseAt = autoCloseAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(Instant closedAt) {
        this.closedAt = closedAt;
    }

    public Instant getWaitingSince() {
        return waitingSince;
    }

    public void setWaitingSince(Instant waitingSince) {
        this.waitingSince = waitingSince;
    }

    public Instant getIdleRemindedAt() {
        return idleRemindedAt;
    }

    public void setIdleRemindedAt(Instant idleRemindedAt) {
        this.idleRemindedAt = idleRemindedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public String getHoldReasonText() {
        return holdReasonText;
    }

    public void setHoldReasonText(String holdReasonText) {
        this.holdReasonText = holdReasonText;
    }
}
