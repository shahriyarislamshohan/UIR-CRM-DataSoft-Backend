package com.datasoft.uir.ticket.api;

import jakarta.validation.constraints.NotNull;
import com.datasoft.uir.file.FileView;
import com.datasoft.uir.ticket.domain.CloseReason;
import com.datasoft.uir.ticket.domain.HoldReason;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.ReporterFeedback;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketStatus;
import java.time.Instant;
import java.util.List;

/**
 * For everyone in the client company. Has no developer names. For a Root User, notes and holdReasonText stay empty.
 * For a Root User and an Internal Solver, the files of returned and dispute stay empty too (11.2). Phase 5 must test this.
 */
public record ClientTicketView(@NotNull String ticketNo, @NotNull String title, @NotNull String product, @NotNull String clientName, @NotNull TicketStatus status, @NotNull Priority priority,
        boolean priorityIsFinal, Instant dueAt, String dueAtChangeReason, boolean clockStopped, boolean late, boolean nearDeadline, @NotNull String withNow, Instant updatedAt,
        long version, @NotNull String description, @NotNull Priority reportedUrgency, Instant issueStartedAt, @NotNull Instant submittedAt,
        @NotNull String reporterName, List<FileView> files, List<Question> questions, ReturnInfo returned, ClientDispute dispute, HoldReason holdReason,
        String solutionNote, CloseReason closeReason, String linkedTicketNo, Rating rating, List<Note> notes,
        @NotNull String supervisorName, String internalSolverName, String holdReasonText, boolean insideStarted, ReporterFeedback reporterFeedback, Instant autoCloseAt, List<TicketAction> availableActions) implements TicketView {
}
