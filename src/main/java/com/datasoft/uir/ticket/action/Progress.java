package com.datasoft.uir.ticket.action;

import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.WorkStatus;
import java.util.Collection;

/** The status of a ticket from the work of all its developers (5.7). The first rule that fits counts. */
record Progress(TicketStatus status, boolean pmMustCheck) {

    static Progress of(Collection<WorkStatus> work) {
        if (work.isEmpty()) {
            throw new IllegalArgumentException("A planned ticket always has a developer");
        }
        if (work.stream().allMatch(status -> status == WorkStatus.DONE)) {
            return new Progress(TicketStatus.IN_PROGRESS, true);
        }
        if (work.contains(WorkStatus.WORKING)) {
            return new Progress(TicketStatus.IN_PROGRESS, false);
        }
        if (work.contains(WorkStatus.PENDING)) {
            return new Progress(TicketStatus.ON_HOLD, false);
        }
        return new Progress(work.contains(WorkStatus.DONE) ? TicketStatus.IN_PROGRESS : TicketStatus.PLANNED, false);
    }
}
