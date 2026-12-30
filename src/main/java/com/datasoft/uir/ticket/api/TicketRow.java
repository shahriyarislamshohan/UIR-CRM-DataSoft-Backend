package com.datasoft.uir.ticket.api;

import jakarta.validation.constraints.NotNull;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.TicketStatus;
import java.time.Instant;

/** One line in a list. withNow is already safe for the person who reads it. */
public record TicketRow(@NotNull String ticketNo, @NotNull String title, @NotNull String product, @NotNull String clientName, @NotNull TicketStatus status, @NotNull Priority priority,
        boolean priorityIsFinal, Instant dueAt, boolean clockStopped, boolean late, boolean nearDeadline, @NotNull String withNow, @NotNull Instant submittedAt, Instant finishedAt, Instant updatedAt,
        long version) {
}
