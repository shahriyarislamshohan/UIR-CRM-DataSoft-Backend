package com.datasoft.uir.ticket.api;

import com.datasoft.uir.file.FileView;
import com.datasoft.uir.ticket.domain.CloseReason;
import com.datasoft.uir.ticket.domain.HoldReason;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.WorkStatus;
import java.time.Instant;
import java.util.List;

/** For a developer of the ticket. Shows only their own work, never the names of the others. Return and dispute are not here: their files are not for developers (11.2). */
public record DeveloperTicketView(String ticketNo, String title, String product, String clientName, TicketStatus status, Priority priority,
        boolean priorityIsFinal, Instant dueAt, String dueAtChangeReason, boolean clockStopped, boolean late, boolean nearDeadline, String withNow, Instant updatedAt,
        long version, String description, Priority reportedUrgency, Instant issueStartedAt,
        String reporterName, List<FileView> files, List<Question> questions, HoldReason holdReason,
        String solutionNote, CloseReason closeReason, String linkedTicketNo, Rating rating, List<Note> notes,
        String datasoftSummary, String pmName, WorkStatus myWorkStatus, HoldReason myPendingReason, String myPendingNote,
        String myDoneNote, boolean othersWorkOnIt, List<TicketAction> availableActions) implements TicketView {
}
