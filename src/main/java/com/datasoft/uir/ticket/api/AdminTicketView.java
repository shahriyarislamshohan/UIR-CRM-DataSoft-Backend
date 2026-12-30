package com.datasoft.uir.ticket.api;

import jakarta.validation.constraints.NotNull;
import com.datasoft.uir.file.FileView;
import com.datasoft.uir.ticket.domain.CloseReason;
import com.datasoft.uir.ticket.domain.HoldReason;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.ReporterFeedback;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import java.time.Instant;
import java.util.List;

/** For the Overall Administrator, who sees both sides: the view of the PM and the inside fields of the client. */
public record AdminTicketView(@NotNull String ticketNo, @NotNull String title, @NotNull String product, @NotNull String clientName, @NotNull TicketStatus status, @NotNull Priority priority,
        boolean priorityIsFinal, Instant dueAt, String dueAtChangeReason, boolean clockStopped, boolean late, boolean nearDeadline, @NotNull String withNow, Instant updatedAt,
        long version, @NotNull String description, @NotNull Priority reportedUrgency, Instant issueStartedAt, @NotNull Instant submittedAt,
        @NotNull String reporterName, List<FileView> files, List<Question> questions, ReturnInfo returned, DatasoftDispute dispute, HoldReason holdReason,
        String solutionNote, CloseReason closeReason, String linkedTicketNo, Rating rating, List<Note> notes,
        String datasoftSummary, TicketRoute route, String analyzerName, String pmName, String generalAdminName, String teamName, boolean pmCheckPending,
        List<PmTicketView.Assignee> assignees, @NotNull String supervisorName, String internalSolverName, String holdReasonText, boolean insideStarted,
        ReporterFeedback reporterFeedback, Instant autoCloseAt, List<TicketAction> availableActions) implements TicketView {
}
