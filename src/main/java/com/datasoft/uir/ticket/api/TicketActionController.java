package com.datasoft.uir.ticket.api;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import com.datasoft.uir.ticket.action.ActionRunner.Ask;
import com.datasoft.uir.ticket.action.IntakeService;
import com.datasoft.uir.ticket.action.PlanService;
import com.datasoft.uir.ticket.action.TicketActionService;
import com.datasoft.uir.ticket.domain.HoldReason;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.WorkStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Every step of a ticket (5.2 and 5.3) has its own path and its own record. Built in phases 4, 5, 6 and 8. adminReason is
 * needed only when the Overall Administrator acts for someone else. The answer is empty when the person may not see the ticket any more. */
@RestController
@RequestMapping("/api/v1")
public class TicketActionController {

    private final TicketActionService actions;
    private final IntakeService intake;
    private final PlanService planning;
    private final TicketReads reads;

    TicketActionController(TicketActionService actions, IntakeService intake, PlanService planning, TicketReads reads) {
        this.actions = actions;
        this.intake = intake;
        this.planning = planning;
        this.reads = reads;
    }

    @PostMapping("/tickets/{ticketNo}/actions/start-review")
    TicketView startReview(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody StartReviewRequest request) {
        actions.startReview(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()));
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/ask-reporter")
    TicketView askReporter(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody AskReporterRequest request) {
        actions.askReporter(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.question());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/answer-reporter")
    TicketView answerReporter(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody AnswerReporterRequest request) {
        actions.answerReporter(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.answer(), request.fileIds());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/solve-myself")
    TicketView solveMyself(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody SolveMyselfRequest request) {
        actions.solveMyself(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.priority(), request.dueAt());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/assign-solver")
    TicketView assignSolver(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody AssignSolverRequest request) {
        actions.assignSolver(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.solverId(), request.priority(), request.dueAt(),
                request.note());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/reject")
    TicketView reject(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody RejectRequest request) {
        actions.reject(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.reason());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/send-to-datasoft")
    TicketView sendToDatasoft(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody SendToDatasoftRequest request) {
        intake.sendToDatasoft(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.productId(), request.summary());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/start-inside")
    TicketView startInside(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody StartInsideRequest request) {
        actions.startInside(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()));
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/hold-inside")
    TicketView holdInside(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody HoldInsideRequest request) {
        actions.holdInside(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.reason());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/resume-inside")
    TicketView resumeInside(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ResumeInsideRequest request) {
        actions.resumeInside(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()));
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/solve-inside")
    TicketView solveInside(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody SolveInsideRequest request) {
        actions.solveInside(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.solutionNote());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/send-back")
    TicketView sendBack(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody SendBackRequest request) {
        actions.sendBack(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.note());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/answer-client")
    TicketView answerClient(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody AnswerClientRequest request) {
        intake.answerClient(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.answer(), request.fileIds());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/accept-return")
    TicketView acceptReturn(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody AcceptReturnRequest request) {
        intake.acceptReturn(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()));
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/disagree")
    TicketView disagree(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody DisagreeRequest request) {
        intake.disagree(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.reason(), request.fileIds(),
                request.stopsOurBusiness());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/feedback-works")
    TicketView feedbackWorks(@PathVariable String ticketNo, @Valid @RequestBody FeedbackWorksRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/feedback-not-working")
    TicketView feedbackNotWorking(@PathVariable String ticketNo, @Valid @RequestBody FeedbackNotWorkingRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/confirm-close")
    TicketView confirmClose(@PathVariable String ticketNo, @Valid @RequestBody ConfirmCloseRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/reopen")
    TicketView reopen(@PathVariable String ticketNo, @Valid @RequestBody ReopenRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/rate")
    TicketView rate(@PathVariable String ticketNo, @Valid @RequestBody RateRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/reassign-supervisor")
    TicketView reassignSupervisor(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ReassignSupervisorRequest request) {
        actions.reassignSupervisor(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.supervisorId());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/route-to-pm")
    TicketView routeToPm(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody RouteToPmRequest request) {
        intake.routeToPm(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.teamId(), request.pmId(), request.note());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/route-to-general")
    TicketView routeToGeneral(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody RouteToGeneralRequest request) {
        intake.routeToGeneral(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.datasoftAdminId(), request.note());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/ask-client")
    TicketView askClient(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody AskClientRequest request) {
        intake.askClient(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.question());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/return")
    TicketView returnTicket(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ReturnTicketRequest request) {
        intake.returnTicket(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.reason(), request.fileIds());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/pm-send-back")
    TicketView pmSendBack(@PathVariable String ticketNo, @Valid @RequestBody PmSendBackRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/plan")
    TicketView plan(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody PlanRequest request) {
        planning.plan(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.priority(), request.dueAt(), request.developerIds(),
                request.note());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/change-assignees")
    TicketView changeAssignees(@PathVariable String ticketNo, @Valid @RequestBody ChangeAssigneesRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/change-deadline")
    TicketView changeDeadline(@PathVariable String ticketNo, @Valid @RequestBody ChangeDeadlineRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/set-work-status")
    TicketView setWorkStatus(@PathVariable String ticketNo, @Valid @RequestBody SetWorkStatusRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/ask-pm-for-help")
    TicketView askPmForHelp(@PathVariable String ticketNo, @Valid @RequestBody AskPmForHelpRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/approve-fix")
    TicketView approveFix(@PathVariable String ticketNo, @Valid @RequestBody ApproveFixRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/reject-fix")
    TicketView rejectFix(@PathVariable String ticketNo, @Valid @RequestBody RejectFixRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/start-general")
    TicketView startGeneral(@PathVariable String ticketNo, @Valid @RequestBody StartGeneralRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/hold-general")
    TicketView holdGeneral(@PathVariable String ticketNo, @Valid @RequestBody HoldGeneralRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/solve-general")
    TicketView solveGeneral(@PathVariable String ticketNo, @Valid @RequestBody SolveGeneralRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/general-needs-coding")
    TicketView generalNeedsCoding(@PathVariable String ticketNo, @Valid @RequestBody GeneralNeedsCodingRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/reassign-analyzer")
    TicketView reassignAnalyzer(@PathVariable String ticketNo, @Valid @RequestBody ReassignAnalyzerRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/reassign-pm")
    TicketView reassignPm(@PathVariable String ticketNo, @Valid @RequestBody ReassignPmRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/actions/admin-set-status")
    TicketView adminSetStatus(@PathVariable String ticketNo, @Valid @RequestBody AdminSetStatusRequest request) {
        throw notBuiltYet();
    }

    record StartReviewRequest(@NotNull Long expectedVersion, @Size(max = 1000) String adminReason) {
    }

    record AskReporterRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String question,
            @Size(max = 1000) String adminReason) {
    }

    record AnswerReporterRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String answer,
            @Size(max = 10) List<@NotNull Long> fileIds, @Size(max = 1000) String adminReason) {
    }

    record SolveMyselfRequest(@NotNull Long expectedVersion, @NotNull Priority priority, Instant dueAt,
            @Size(max = 1000) String adminReason) {
    }

    record AssignSolverRequest(@NotNull Long expectedVersion, @NotNull Long solverId, @NotNull Priority priority, Instant dueAt,
            @Size(max = 5000) String note, @Size(max = 1000) String adminReason) {
    }

    record RejectRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 1000) String reason,
            @Size(max = 1000) String adminReason) {
    }

    record SendToDatasoftRequest(@NotNull Long expectedVersion, @NotNull Long productId, @Size(max = 5000) String summary,
            @Size(max = 1000) String adminReason) {
    }

    record StartInsideRequest(@NotNull Long expectedVersion, @Size(max = 1000) String adminReason) {
    }

    record HoldInsideRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 500) String reason,
            @Size(max = 1000) String adminReason) {
    }

    record ResumeInsideRequest(@NotNull Long expectedVersion, @Size(max = 1000) String adminReason) {
    }

    record SolveInsideRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String solutionNote,
            @Size(max = 1000) String adminReason) {
    }

    record SendBackRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String note,
            @Size(max = 1000) String adminReason) {
    }

    record AnswerClientRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String answer,
            @Size(max = 10) List<@NotNull Long> fileIds, @Size(max = 1000) String adminReason) {
    }

    record AcceptReturnRequest(@NotNull Long expectedVersion, @Size(max = 1000) String adminReason) {
    }

    record DisagreeRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String reason,
            @NotEmpty @Size(max = 10) List<@NotNull Long> fileIds, @NotNull Boolean stopsOurBusiness, @Size(max = 1000) String adminReason) {
    }

    record FeedbackWorksRequest(@NotNull Long expectedVersion, @Size(max = 1000) String adminReason) {
    }

    record FeedbackNotWorkingRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 1000) String reason,
            @Size(max = 1000) String adminReason) {
    }

    record ConfirmCloseRequest(@NotNull Long expectedVersion, @Size(max = 1000) String adminReason) {
    }

    record ReopenRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 1000) String reason,
            @Size(max = 1000) String adminReason) {
    }

    record RateRequest(@NotNull Long expectedVersion, @NotNull @Min(1) @Max(5) Integer stars, @Size(max = 1000) String comment,
            @Size(max = 1000) String adminReason) {
    }

    record ReassignSupervisorRequest(@NotNull Long expectedVersion, @NotNull Long supervisorId, @Size(max = 1000) String adminReason) {
    }

    record RouteToPmRequest(@NotNull Long expectedVersion, @NotNull Long teamId, @NotNull Long pmId, @Size(max = 5000) String note,
            @Size(max = 1000) String adminReason) {
    }

    record RouteToGeneralRequest(@NotNull Long expectedVersion, @NotNull Long datasoftAdminId, @Size(max = 5000) String note,
            @Size(max = 1000) String adminReason) {
    }

    record AskClientRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String question,
            @Size(max = 1000) String adminReason) {
    }

    record ReturnTicketRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String reason,
            @NotEmpty @Size(max = 10) List<@NotNull Long> fileIds, @Size(max = 1000) String adminReason) {
    }

    record PmSendBackRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String note,
            @Size(max = 1000) String adminReason) {
    }

    record PlanRequest(@NotNull Long expectedVersion, @NotNull Priority priority, Instant dueAt,
            @NotEmpty List<@NotNull Long> developerIds, @Size(max = 5000) String note, @Size(max = 1000) String adminReason) {
    }

    record ChangeAssigneesRequest(@NotNull Long expectedVersion, @NotEmpty List<@NotNull Long> developerIds,
            @Size(max = 1000) String adminReason) {
    }

    record ChangeDeadlineRequest(@NotNull Long expectedVersion, @NotNull Instant dueAt, @NotBlank @Size(max = 1000) String reason,
            @Size(max = 1000) String adminReason) {
    }

    record SetWorkStatusRequest(@NotNull Long expectedVersion, @NotNull WorkStatus workStatus, HoldReason pendingReason,
            @Size(max = 1000) String note, @Size(max = 1000) String adminReason) {
    }

    record AskPmForHelpRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String text,
            @Size(max = 1000) String adminReason) {
    }

    record ApproveFixRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String publicNote,
            @Size(max = 1000) String adminReason) {
    }

    record RejectFixRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String note,
            @NotEmpty List<@NotNull Long> developerIds, @Size(max = 1000) String adminReason) {
    }

    record StartGeneralRequest(@NotNull Long expectedVersion, @Size(max = 1000) String adminReason) {
    }

    record HoldGeneralRequest(@NotNull Long expectedVersion, @NotNull HoldReason reason, @Size(max = 1000) String adminReason) {
    }

    record SolveGeneralRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String publicNote,
            @Size(max = 1000) String adminReason) {
    }

    record GeneralNeedsCodingRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 5000) String note,
            @Size(max = 1000) String adminReason) {
    }

    record ReassignAnalyzerRequest(@NotNull Long expectedVersion, @NotNull Long analyzerId, @Size(max = 1000) String adminReason) {
    }

    record ReassignPmRequest(@NotNull Long expectedVersion, @NotNull Long pmId, @Size(max = 1000) String adminReason) {
    }

    record AdminSetStatusRequest(@NotNull Long expectedVersion, @NotNull TicketStatus status, @NotBlank @Size(max = 1000) String adminReason) {
    }
}
