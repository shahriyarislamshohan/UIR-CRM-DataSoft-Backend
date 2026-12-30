package com.datasoft.uir.ticket.api;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.dispute.ProblemOwner;
import com.datasoft.uir.file.FileView;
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

    @GetMapping("/ticket-drafts")
    PageResponse<DraftView> drafts(@Valid @ParameterObject PageQuery paging) {
        throw notBuiltYet();
    }

    @PostMapping("/ticket-drafts")
    DraftView addDraft(@Valid @RequestBody DraftRequest request) {
        throw notBuiltYet();
    }

    @PutMapping("/ticket-drafts/{id}")
    DraftView changeDraft(@PathVariable long id, @Valid @RequestBody DraftRequest request) {
        throw notBuiltYet();
    }

    @DeleteMapping("/ticket-drafts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteDraft(@PathVariable long id) {
        throw notBuiltYet();
    }

    @GetMapping("/tickets/similar")
    List<SimilarTicket> similarTickets(@RequestParam Long productId, @RequestParam String text) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets")
    TicketView submit(@Valid @RequestBody SubmitRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/tickets")
    PageResponse<TicketRow> tickets(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<TicketStatus> status,
            @RequestParam(required = false) List<Priority> priority,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) Long clientId,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) Boolean late,
            @RequestParam(required = false) Boolean general,
            @RequestParam(required = false) TicketSort sort,
            @Valid @ParameterObject PageQuery paging) {
        throw notBuiltYet();
    }

    @GetMapping("/tickets/{ticketNo}")
    TicketView ticket(@PathVariable String ticketNo) {
        throw notBuiltYet();
    }

    @GetMapping("/tickets/{ticketNo}/tracking")
    TrackingView tracking(@PathVariable String ticketNo) {
        throw notBuiltYet();
    }

    @GetMapping("/tickets/{ticketNo}/history")
    PageResponse<HistoryLine> history(@PathVariable String ticketNo, @Valid @ParameterObject PageQuery paging) {
        throw notBuiltYet();
    }

    @GetMapping("/tickets/{ticketNo}/datasoft-preview")
    DatasoftPreview datasoftPreview(@PathVariable String ticketNo, @RequestParam(required = false) Long productId) {
        throw notBuiltYet();
    }

    @GetMapping("/tickets/{ticketNo}/route-suggestion")
    RouteSuggestion routeSuggestion(@PathVariable String ticketNo) {
        throw notBuiltYet();
    }

    @GetMapping("/tickets/{ticketNo}/deadline-suggestion")
    DeadlineSuggestion deadlineSuggestion(@PathVariable String ticketNo, @RequestParam Priority priority) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/notes")
    TicketView addNote(@PathVariable String ticketNo, @Valid @RequestBody NoteRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/dispute/ask-pm")
    TicketView askPm(@PathVariable String ticketNo, @Valid @RequestBody AskPmRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/dispute/pm-opinion")
    TicketView givePmOpinion(@PathVariable String ticketNo, @Valid @RequestBody PmOpinionRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/dispute/recheck")
    TicketView finishRecheck(@PathVariable String ticketNo, @Valid @RequestBody RecheckRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/dispute/proposal")
    TicketView proposeOwner(@PathVariable String ticketNo, @Valid @RequestBody ProposalRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/dispute/proposal/confirm")
    TicketView confirmProposal(@PathVariable String ticketNo, @Valid @RequestBody ConfirmProposalRequest request) {
        throw notBuiltYet();
    }

    /** The paging is for the finished work. The open work is always complete. */
    @GetMapping("/my-work")
    MyWork myWork(@Valid @ParameterObject PageQuery paging) {
        throw notBuiltYet();
    }

    /** The only names that sort accepts. */
    enum TicketSort {
        NEWEST,
        OLDEST,
        DEADLINE,
        PRIORITY,
        UPDATED
    }

    /** All fields may be empty: a draft is not finished yet. */
    record DraftRequest(Long productId, @Size(max = 200) String title, @Size(max = 10000) String description, Priority urgency,
            Instant issueStartedAt, @Size(max = 10) List<@NotNull Long> fileIds) {
    }

    record DraftView(long id, Long productId, String title, String description, Priority urgency, Instant issueStartedAt, List<FileView> files,
            Instant updatedAt) {
    }

    record SimilarTicket(String ticketNo, String title, TicketStatus status, boolean canOpen) {
    }

    record SubmitRequest(@NotNull Long productId, @NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 10000) String description,
            @NotNull Priority urgency, Instant issueStartedAt, @Size(max = 10) List<@NotNull Long> fileIds, Long draftId, String linkedTicketNo) {
    }

    enum StepState {
        DONE,
        NOW,
        TODO
    }

    record TrackingStep(String label, StepState state, Instant at) {
    }

    record TrackingView(String ticketNo, String title, TicketStatus status, String withNow, Instant dueAt, boolean clockStopped,
            List<TrackingStep> steps, List<HistoryLine> updates) {
    }

    /** actorName and message are already safe for the person who reads them. */
    record HistoryLine(Instant at, String actorName, String message, TicketStatus fromStatus, TicketStatus toStatus) {
    }

    /** Exactly what Datasoft gets. */
    record DatasoftPreview(String ticketNo, String title, String description, String product, String clientName, String reporterName,
            Priority urgency, Instant issueStartedAt, List<FileView> files,
            boolean canSend, List<String> problems) {
    }

    record RouteSuggestion(Long teamId, String teamName, Long pmId, String pmName) {
    }

    /** dueAt is null for LOW: the PM chooses the date. */
    record DeadlineSuggestion(Priority priority, Instant dueAt) {
    }

    record NoteRequest(@NotNull Long expectedVersion, @NotNull Visibility visibility, @NotBlank @Size(max = 5000) String text) {
    }

    record AskPmRequest(@NotNull Long expectedVersion, @NotNull Long pmId) {
    }

    record PmOpinionRequest(@NotNull Long expectedVersion, @NotNull ProblemOwner owner, @NotBlank @Size(max = 5000) String text) {
    }

    record RecheckRequest(@NotNull Long expectedVersion, @NotNull ProblemOwner owner, @NotBlank @Size(max = 5000) String note) {
    }

    record ProposalRequest(@NotNull Long expectedVersion, @NotNull ProblemOwner owner, @NotBlank @Size(max = 5000) String note) {
    }

    record ConfirmProposalRequest(@NotNull Long expectedVersion) {
    }

    record MyWork(List<TicketRow> todo, List<TicketRow> working, PageResponse<TicketRow> done) {
    }
}
