package com.datasoft.uir.ticket.api;

import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.TicketStatus;
import java.time.Instant;

/** One line in a list. withNow is already safe for the person who reads it. */
public record TicketRow(String ticketNo, String title, String product, String clientName, TicketStatus status, Priority priority,
        boolean priorityIsFinal, Instant dueAt, boolean clockStopped, boolean late, boolean nearDeadline, String withNow, Instant updatedAt,
        long version) {
}
