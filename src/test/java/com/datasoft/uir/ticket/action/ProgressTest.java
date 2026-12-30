package com.datasoft.uir.ticket.action;

import static com.datasoft.uir.ticket.domain.WorkStatus.DONE;
import static com.datasoft.uir.ticket.domain.WorkStatus.PENDING;
import static com.datasoft.uir.ticket.domain.WorkStatus.TODO;
import static com.datasoft.uir.ticket.domain.WorkStatus.WORKING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.datasoft.uir.ticket.domain.TicketStatus;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The 5 rules of 5.7, in their order. */
class ProgressTest {

    @Test
    void allDoneMeansThePmMustCheck() {
        assertThat(Progress.of(List.of(DONE))).isEqualTo(new Progress(TicketStatus.IN_PROGRESS, true));
        assertThat(Progress.of(List.of(DONE, DONE))).isEqualTo(new Progress(TicketStatus.IN_PROGRESS, true));
    }

    @Test
    void oneWhoWorksIsEnough() {
        assertThat(Progress.of(List.of(TODO, PENDING, DONE, WORKING))).isEqualTo(new Progress(TicketStatus.IN_PROGRESS, false));
    }

    @Test
    void nobodyWorksAndOneWaits() {
        assertThat(Progress.of(List.of(TODO, PENDING, DONE))).isEqualTo(new Progress(TicketStatus.ON_HOLD, false));
    }

    @Test
    void someAreDoneAndTheRestHasNotStarted() {
        assertThat(Progress.of(List.of(TODO, DONE))).isEqualTo(new Progress(TicketStatus.IN_PROGRESS, false));
    }

    @Test
    void nobodyHasStarted() {
        assertThat(Progress.of(List.of(TODO, TODO))).isEqualTo(new Progress(TicketStatus.PLANNED, false));
        assertThatThrownBy(() -> Progress.of(List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
