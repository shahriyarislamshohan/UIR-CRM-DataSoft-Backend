package com.datasoft.uir.ticket.action;

import com.datasoft.uir.ticket.action.ActionRunner.Ask;
import com.datasoft.uir.ticket.domain.HoldReason;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Requests that need no coding (UC16). The Datasoft Administrator solves them alone. */
@Service
@Transactional
public class GeneralService {

    private final ActionRunner runner;
    private final Handing handing;

    public GeneralService(ActionRunner runner, Handing handing) {
        this.runner = runner;
        this.handing = handing;
    }

    public void start(Ask ask) {
        runner.act(ask, TicketAction.START_GENERAL, step -> {
            Ticket ticket = step.ticket;
            ticket.setHoldReasonCode(null);
            step.moveTo(TicketStatus.IN_PROGRESS);
            step.history(Visibility.BOTH, Texts.all("Started working"));
            step.inform(ticket.getSupervisor(), "In Progress: " + ticket.getTicketNo());
            step.inform(ticket.getAnalyzer(), "In Progress: " + ticket.getTicketNo());
            step.inform(ticket.getReporter(), "Work has started: " + ticket.getTicketNo());
        });
    }

    public void hold(Ask ask, HoldReason reason) {
        runner.act(ask, TicketAction.HOLD_GENERAL, step -> {
            Ticket ticket = step.ticket;
            ticket.setHoldReasonCode(reason);
            step.moveTo(TicketStatus.ON_HOLD);
            step.history(Visibility.BOTH, Texts.all("Put the work on hold: " + reason.text()));
            step.inform(ticket.getSupervisor(), "On Hold: " + ticket.getTicketNo());
            step.inform(ticket.getAnalyzer(), "On Hold: " + ticket.getTicketNo());
        });
    }

    public void solve(Ask ask, String publicNote) {
        runner.act(ask, TicketAction.SOLVE_GENERAL, step -> {
            handing.solved(step, publicNote);
            step.history(Visibility.BOTH, Texts.all("Finished the request. It is solved"));
            handing.tellSolved(step);
        });
    }

    public void needsCoding(Ask ask, String note) {
        runner.act(ask, TicketAction.GENERAL_NEEDS_CODING, step -> {
            handing.stopWork(step, null);
            step.ticket.setRoute(TicketRoute.DATASOFT_DEV);
            step.moveTo(TicketStatus.WITH_DATASOFT);
            step.note(Visibility.DATASOFT, note);
            step.history(Visibility.BOTH, new Texts("Datasoft checks who solves it", null, "Sent it back to the Analyzer. It needs coding: " + note.strip(), null));
            step.needs(step.ticket.getAnalyzer(), "Needs coding: " + step.ticket.getTicketNo());
        });
    }
}
