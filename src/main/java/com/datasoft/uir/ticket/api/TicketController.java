package com.datasoft.uir.ticket.api;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.dispute.ProblemOwner;
import com.datasoft.uir.file.FileView;
import com.datasoft.uir.ticket.action.DisputeService;
import com.datasoft.uir.ticket.action.SubmitService;
import com.datasoft.uir.ticket.action.SubmitService.NewTicket;
import com.datasoft.uir.team.TeamController.DeveloperWorkload;
import com.datasoft.uir.ticket.action.ActionRunner.Ask;
import com.datasoft.uir.ticket.action.TicketActionService;
import com.datasoft.uir.ticket.domain.HoldReason;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Tickets, drafts and reading (UC7, UC10, UC11, UC12, UC14, UC15, UC24, UC26). Built in phases 4, 5, 6 and 11. */
@RestController
@RequestMapping("/api/v1")
public class TicketController {

    private final TicketReads reads;
    private final Drafts drafts;
    private final SubmitService submits;
    private final TicketActionService actions;
    private final DisputeService disputes;

    TicketController(TicketReads reads, Drafts drafts, SubmitService submits, TicketActionService actions, DisputeService disputes) {
        this.reads = reads;
        this.drafts = drafts;
        this.submits = submits;
        this.actions = actions;
        this.disputes = disputes;
    }

    /** Products and supervisor for the form "Report a Problem". */
    @GetMapping("/ticket-form")
    NewTicketForm newTicketForm(@Me CurrentUser me) {
        return reads.newTicketForm(me);
    }

    @GetMapping("/ticket-drafts/{id}")
    DraftView draft(@Me CurrentUser me, @PathVariable long id) {
        return drafts.get(me, id);
    }

    @GetMapping("/ticket-drafts")
    PageResponse<DraftView> drafts(@Me CurrentUser me, @Valid @ParameterObject PageQuery paging) {
        return drafts.list(me, paging);
    }

    @PostMapping("/ticket-drafts")
    DraftView addDraft(@Me CurrentUser me, @Valid @RequestBody DraftRequest request) {
        return drafts.add(me, request);
    }

    @PutMapping("/ticket-drafts/{id}")
    DraftView changeDraft(@Me CurrentUser me, @PathVariable long id, @Valid @RequestBody DraftRequest request) {
        return drafts.change(me, id, request);
    }

    @DeleteMapping("/ticket-drafts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteDraft(@Me CurrentUser me, @PathVariable long id) {
        drafts.delete(me, id);
    }

    @GetMapping("/tickets/similar")
    List<SimilarTicket> similarTickets(@Me CurrentUser me, @RequestParam Long productId, @RequestParam String text) {
        return reads.similar(me, productId, text);
    }

    @PostMapping("/tickets")
    TicketView submit(@Me CurrentUser me, @Valid @RequestBody SubmitRequest request) {
        String ticketNo = submits.submit(me, new NewTicket(request.productId(), request.title(), request.description(), request.urgency(),
                request.issueStartedAt(), request.fileIds(), request.draftId(), request.linkedTicketNo()));
        return reads.ticket(me, ticketNo);
    }

    @GetMapping("/tickets")
    PageResponse<TicketRow> tickets(
            @Me CurrentUser me,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<TicketStatus> status,
            @RequestParam(required = false) List<Priority> priority,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) Long clientId,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) Boolean late,
            @RequestParam(required = false) Boolean general,
            @RequestParam(required = false) TicketGroup group,
            @RequestParam(required = false) TicketSort sort,
            @RequestParam(defaultValue = "false") boolean turned,
            @Valid @ParameterObject PageQuery paging) {
        return reads.list(me, new TicketFilter(q, status, priority, productId, clientId, from, to, late, general, group), sort, turned, paging);
    }

    /** What the filters above the list can offer. */
    @GetMapping("/ticket-filters")
    TicketFilters ticketFilters(@Me CurrentUser me) {
        return reads.filters(me);
    }

    @GetMapping("/tickets/{ticketNo}")
    TicketView ticket(@Me CurrentUser me, @PathVariable String ticketNo) {
        return reads.ticket(me, ticketNo);
    }

    /** People and dates to choose from, for the actions that this person may do now. */
    @GetMapping("/tickets/{ticketNo}/choices")
    TicketChoices choices(@Me CurrentUser me, @PathVariable String ticketNo) {
        return reads.choices(me, ticketNo);
    }

    @GetMapping("/tickets/{ticketNo}/tracking")
    TrackingView tracking(@Me CurrentUser me, @PathVariable String ticketNo) {
        return reads.tracking(me, ticketNo);
    }

    @GetMapping("/tickets/{ticketNo}/history")
    PageResponse<HistoryLine> history(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @ParameterObject PageQuery paging) {
        return reads.history(me, ticketNo, paging);
    }

    @GetMapping("/tickets/{ticketNo}/datasoft-preview")
    DatasoftPreview datasoftPreview(@Me CurrentUser me, @PathVariable String ticketNo, @RequestParam(required = false) Long productId) {
        return reads.datasoftPreview(me, ticketNo, productId);
    }

    @GetMapping("/tickets/{ticketNo}/route-suggestion")
    RouteSuggestion routeSuggestion(@Me CurrentUser me, @PathVariable String ticketNo) {
        return reads.routeSuggestion(me, ticketNo);
    }

    @GetMapping("/tickets/{ticketNo}/deadline-suggestion")
    DeadlineSuggestion deadlineSuggestion(@Me CurrentUser me, @PathVariable String ticketNo, @RequestParam Priority priority) {
        return reads.deadlineSuggestion(me, ticketNo, priority);
    }

    @PostMapping("/tickets/{ticketNo}/notes")
    TicketView addNote(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody NoteRequest request) {
        actions.addNote(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.visibility(), request.text());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/dispute/ask-pm")
    TicketView askPm(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody AskPmRequest request) {
        disputes.askPm(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.pmId());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/dispute/pm-opinion")
    TicketView givePmOpinion(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody PmOpinionRequest request) {
        disputes.pmOpinion(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.owner(), request.text());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/dispute/recheck")
    TicketView finishRecheck(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody RecheckRequest request) {
        disputes.recheck(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.owner(), request.note());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/dispute/proposal")
    TicketView proposeOwner(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ProposalRequest request) {
        disputes.propose(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.owner(), request.note());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/dispute/proposal/confirm")
    TicketView confirmProposal(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ConfirmProposalRequest request) {
        disputes.confirm(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()));
        return reads.afterAction(me, ticketNo);
    }

    /** The paging is for the finished work. The open work is always complete. */
    @GetMapping("/my-work")
    MyWork myWork(@Me CurrentUser me, @Valid @ParameterObject PageQuery paging) {
        return reads.myWork(me, paging);
    }

    /** The only names that sort accepts. */
    enum TicketSort {
        NEWEST,
        OLDEST,
        DEADLINE,
        PRIORITY,
        UPDATED,
        TITLE,
        CLIENT,
        STATUS
    }

    /** All fields may be empty: a draft is not finished yet. */
    record DraftRequest(Long productId, @Size(max = 200) String title, @Size(max = 10000) String description, Priority urgency,
            Instant issueStartedAt, @Size(max = 10) List<@NotNull Long> fileIds, @Size(max = 20) String linkedTicketNo) {
    }

    record ProductChoice(long id, @NotNull String name, boolean supported) {
    }

    /** supervisorName is null when the administrator has not chosen one. Then nothing can be submitted. */
    record NewTicketForm(List<ProductChoice> products, String supervisorName) {
    }

    record TicketFilter(String q, List<TicketStatus> status, List<Priority> priority, Long productId, Long clientId, LocalDate from, LocalDate to,
            Boolean late, Boolean general, TicketGroup group) {
    }

    /** A product belongs to one company, so the same name can be there more than once. */
    record FilterProduct(long id, @NotNull String name, long clientId) {
    }

    record FilterClient(long id, @NotNull String name) {
    }

    record TicketFilters(List<FilterProduct> products, List<FilterClient> clients) {
    }

    /** isBackup: stands in for the supervisor during leave days. */
    record PersonChoice(long id, @NotNull String fullName, int openTasks, boolean isBackup) {
    }

    /** within is a text such as "Within 2 hours". Both are null for LOW, because a person picks the date. */
    record DeadlineChoice(@NotNull Priority priority, String within, Instant dueAt) {
    }

    /** teamId is null when this PM leads no team of the client. Then the PM can only be asked for an opinion. */
    record PmChoice(long id, @NotNull String fullName, Long teamId, String teamName, boolean suggested) {
    }

    /** developers have names, so only someone who may plan this ticket gets them. reopenDaysLeft: 0 is the last day, null when it is not possible. */
    record TicketChoices(List<PersonChoice> solvers, List<PersonChoice> supervisors, boolean supervisorIsOnLeave, List<DeadlineChoice> deadlines,
            List<ProductChoice> products, List<PmChoice> pms, List<PersonChoice> datasoftAdmins,
            List<DeveloperWorkload> developers, List<PersonChoice> newAnalyzers, List<PersonChoice> newPms,
            Integer reopenDaysLeft) {
    }

    record DraftView(long id, Long productId, String title, String description, Priority urgency, Instant issueStartedAt, List<FileView> files,
            String linkedTicketNo, Instant updatedAt) {
    }

    /** Never has the name of the person who wrote it. */
    record SimilarTicket(@NotNull String ticketNo, @NotNull String title, @NotNull TicketStatus status, @NotNull Priority priority,
            @NotNull Instant submittedAt, boolean canOpen) {
    }

    record SubmitRequest(@NotNull Long productId, @NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 10000) String description,
            @NotNull Priority urgency, Instant issueStartedAt, @Size(max = 10) List<@NotNull Long> fileIds, Long draftId, String linkedTicketNo) {
    }

    enum StepState {
        DONE,
        NOW,
        TODO
    }

    record TrackingStep(@NotNull String label, @NotNull StepState state, Instant at) {
    }

    record TrackingView(@NotNull String ticketNo, @NotNull String title, @NotNull TicketStatus status, @NotNull String withNow, Instant dueAt,
            boolean clockStopped, boolean late, boolean nearDeadline, List<TrackingStep> steps, List<HistoryLine> updates) {
    }

    /** actorName and message are already safe for the person who reads them. */
    record HistoryLine(@NotNull Instant at, @NotNull String actorName, @NotNull String message, TicketStatus fromStatus, @NotNull TicketStatus toStatus) {
    }

    /** Exactly what Datasoft gets. problem and problems say why it cannot be sent. */
    record DatasoftPreview(@NotNull String ticketNo, @NotNull String title, @NotNull String description, @NotNull String product,
            @NotNull String clientName, @NotNull String reporterName, @NotNull Priority urgency, Instant issueStartedAt, String linkedTicketNo, List<FileView> files,
            boolean canSend, ErrorCode problem, List<String> problems) {
    }

    record RouteSuggestion(Long teamId, String teamName, Long pmId, String pmName) {
    }

    /** dueAt is null for LOW: the PM chooses the date. */
    record DeadlineSuggestion(@NotNull Priority priority, Instant dueAt) {
    }

    record NoteRequest(@NotNull Long expectedVersion, @NotNull Visibility visibility, @NotBlank @Size(max = 5000) String text,
            @Size(max = 1000) String adminReason) {
    }

    record AskPmRequest(@NotNull Long expectedVersion, @NotNull Long pmId, @Size(max = 1000) String adminReason) {
    }

    record PmOpinionRequest(@NotNull Long expectedVersion, @NotNull ProblemOwner owner, @NotBlank @Size(max = 5000) String text, @Size(max = 1000) String adminReason) {
    }

    record RecheckRequest(@NotNull Long expectedVersion, @NotNull ProblemOwner owner, @NotBlank @Size(max = 5000) String note, @Size(max = 1000) String adminReason) {
    }

    record ProposalRequest(@NotNull Long expectedVersion, @NotNull ProblemOwner owner, @NotBlank @Size(max = 5000) String note, @Size(max = 1000) String adminReason) {
    }

    record ConfirmProposalRequest(@NotNull Long expectedVersion, @Size(max = 1000) String adminReason) {
    }

    /** pendingReason is set while the developer waits. forColleague: the work of someone on leave. */
    record BoardCard(@NotNull TicketRow ticket, HoldReason pendingReason, boolean forColleague) {
    }

    record MyWork(List<BoardCard> todo, List<BoardCard> working, @NotNull PageResponse<BoardCard> done) {
    }
}
