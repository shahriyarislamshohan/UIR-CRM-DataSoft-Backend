package com.datasoft.uir.ticket.api;

import com.datasoft.uir.file.FileView;
import com.datasoft.uir.ticket.domain.CloseReason;
import com.datasoft.uir.ticket.domain.HoldReason;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.WorkStatus;
import java.time.Instant;
import java.util.List;

/** For the PM of the ticket. Only this view and AdminTicketView have all developer names. */
public record PmTicketView(String ticketNo, String title, String product, String clientName, TicketStatus status, Priority priority,
        boolean priorityIsFinal, Instant dueAt, String dueAtChangeReason, boolean clockStopped, boolean late, boolean nearDeadline, String withNow, Instant updatedAt,
        long version, String description, Priority reportedUrgency, Instant issueStartedAt,
        String reporterName, List<FileView> files, List<Question> questions, ReturnInfo returned, DatasoftDispute dispute, HoldReason holdReason,
        String solutionNote, CloseReason closeReason, String linkedTicketNo, Rating rating, List<Note> notes,
        String datasoftSummary, TicketRoute route, String analyzerName, String pmName, String generalAdminName, String teamName, boolean pmCheckPending,
        List<Assignee> assignees, List<TicketAction> availableActions) implements TicketView {

    public record Assignee(long developerId, String fullName, WorkStatus workStatus, HoldReason pendingReason, String pendingNote, String doneNote,
            Instant assignedAt) {
    }
}
