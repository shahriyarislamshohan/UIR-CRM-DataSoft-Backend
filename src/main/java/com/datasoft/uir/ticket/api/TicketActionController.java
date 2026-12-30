package com.datasoft.uir.ticket.api;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import com.datasoft.uir.ticket.action.ActionRunner.Ask;
import com.datasoft.uir.ticket.action.CorrectionService;
import com.datasoft.uir.ticket.action.CorrectionService.Holder;
import com.datasoft.uir.ticket.action.FinishService;
import com.datasoft.uir.ticket.action.GeneralService;
import com.datasoft.uir.ticket.action.IntakeService;
import com.datasoft.uir.ticket.action.PlanService;
import com.datasoft.uir.ticket.action.TicketActionService;
import com.datasoft.uir.ticket.action.WorkService;
import com.datasoft.uir.ticket.domain.HoldReason;
import com.datasoft.uir.ticket.domain.Priority;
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

/** Every step of a ticket (5.2 and 5.3) has its own path and its own record. adminReason is
 * needed only when the Overall Administrator acts for someone else. The answer is empty when the person may not see the ticket any more. */
@RestController
@RequestMapping("/api/v1")
public class TicketActionController {

    private final TicketActionService actions;
    private final IntakeService intake;
    private final PlanService planning;
    private final WorkService work;
    private final GeneralService general;
    private final CorrectionService corrections;
    private final FinishService finish;
    private final TicketReads reads;

    TicketActionController(TicketActionService actions, IntakeService intake, PlanService planning, WorkService work, GeneralService general,
            CorrectionService corrections, FinishService finish, TicketReads reads) {
        this.actions = actions;
        this.intake = intake;
        this.planning = planning;
        this.work = work;
        this.general = general;
        this.corrections = corrections;
        this.finish = finish;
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
    TicketView feedbackWorks(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody FeedbackWorksRequest request) {
        finish.works(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()));
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/feedback-not-working")
    TicketView feedbackNotWorking(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody FeedbackNotWorkingRequest request) {
        finish.stillNotWorking(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.reason());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/confirm-close")
    TicketView confirmClose(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ConfirmCloseRequest request) {
        finish.confirmClose(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()));
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/reopen")
    TicketView reopen(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ReopenRequest request) {
        finish.reopen(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.reason());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/rate")
    TicketView rate(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody RateRequest request) {
        finish.rate(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.stars(), request.comment());
        return reads.afterAction(me, ticketNo);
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
    TicketView pmSendBack(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody PmSendBackRequest request) {
        planning.sendBack(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.note());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/plan")
    TicketView plan(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody PlanRequest request) {
        planning.plan(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.priority(), request.dueAt(), request.developerIds(),
                request.note());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/change-assignees")
    TicketView changeAssignees(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ChangeAssigneesRequest request) {
        planning.changeAssignees(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.developerIds());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/change-deadline")
    TicketView changeDeadline(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ChangeDeadlineRequest request) {
        planning.changeDeadline(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.dueAt(), request.reason());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/set-work-status")
    TicketView setWorkStatus(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody SetWorkStatusRequest request) {
        work.setStatus(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.workStatus(), request.pendingReason(), request.note(),
                request.workId());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/ask-pm-for-help")
    TicketView askPmForHelp(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody AskPmForHelpRequest request) {
        work.askForHelp(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.text());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/approve-fix")
    TicketView approveFix(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ApproveFixRequest request) {
        planning.approveFix(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.publicNote());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/reject-fix")
    TicketView rejectFix(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody RejectFixRequest request) {
        planning.rejectFix(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.note(), request.developerIds());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/start-general")
    TicketView startGeneral(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody StartGeneralRequest request) {
        general.start(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()));
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/hold-general")
    TicketView holdGeneral(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody HoldGeneralRequest request) {
        general.hold(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.reason());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/solve-general")
    TicketView solveGeneral(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody SolveGeneralRequest request) {
        general.solve(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.publicNote());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/general-needs-coding")
    TicketView generalNeedsCoding(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody GeneralNeedsCodingRequest request) {
        general.needsCoding(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.note());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/reassign-analyzer")
    TicketView reassignAnalyzer(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ReassignAnalyzerRequest request) {
        corrections.reassignAnalyzer(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.analyzerId());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/reassign-pm")
    TicketView reassignPm(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody ReassignPmRequest request) {
        corrections.reassignPm(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.pmId());
        return reads.afterAction(me, ticketNo);
    }

    @PostMapping("/tickets/{ticketNo}/actions/admin-set-status")
    TicketView adminSetStatus(@Me CurrentUser me, @PathVariable String ticketNo, @Valid @RequestBody AdminSetStatusRequest request) {
        corrections.moveTo(new Ask(me, ticketNo, request.expectedVersion(), request.adminReason()), request.holder());
        return reads.afterAction(me, ticketNo);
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

    /** workId is needed only for someone who can speak for more than one developer of the ticket: the Overall Administrator, or a backup. */
    record SetWorkStatusRequest(@NotNull Long expectedVersion, @NotNull WorkStatus workStatus, HoldReason pendingReason,
            @Size(max = 1000) String note, Long workId, @Size(max = 1000) String adminReason) {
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

    /** The status follows from the person who gets the ticket. */
    record AdminSetStatusRequest(@NotNull Long expectedVersion, @NotNull Holder holder, @NotBlank @Size(max = 1000) String adminReason) {
    }
}
