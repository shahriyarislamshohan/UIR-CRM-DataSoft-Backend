package com.datasoft.uir.ticket.api;

import jakarta.validation.constraints.NotNull;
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
public record DeveloperTicketView(@NotNull String ticketNo, @NotNull String title, @NotNull String product, @NotNull String clientName, @NotNull TicketStatus status, @NotNull Priority priority,
        boolean priorityIsFinal, Instant dueAt, String dueAtChangeReason, boolean clockStopped, boolean late, boolean nearDeadline, @NotNull String withNow, Instant updatedAt,
        long version, @NotNull String description, @NotNull Priority reportedUrgency, Instant issueStartedAt, @NotNull Instant submittedAt,
        @NotNull String reporterName, List<FileView> files, List<Question> questions, HoldReason holdReason,
        String solutionNote, CloseReason closeReason, String linkedTicketNo, Rating rating, List<Note> notes,
        String datasoftSummary, String pmName, @NotNull WorkStatus myWorkStatus, HoldReason myPendingReason, String myPendingNote,
        String myDoneNote, List<OwnWork> myWorks, boolean othersWorkOnIt, List<TicketAction> availableActions) implements TicketView {

    /** The own work first, then the work of people on leave who have this person as backup. Without names. */
    public record OwnWork(long workId, boolean forColleague, @NotNull WorkStatus workStatus) {
    }
}
