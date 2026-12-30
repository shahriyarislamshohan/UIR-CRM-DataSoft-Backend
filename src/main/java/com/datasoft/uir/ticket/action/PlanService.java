package com.datasoft.uir.ticket.action;

import static com.datasoft.uir.ticket.action.ActionRunner.broken;

import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.ticket.action.ActionRunner.Ask;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketAssignment;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.ticket.domain.WorkStatus;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.UserStatus;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The PM plans the work, changes the plan and checks the fix (UC14, UC18). */
@Service
@Transactional
public class PlanService {

    private final ActionRunner runner;
    private final Developers developers;
    private final DeadlineService deadlines;
    private final Handing handing;

    public PlanService(ActionRunner runner, Developers developers, DeadlineService deadlines, Handing handing) {
        this.runner = runner;
        this.developers = developers;
        this.deadlines = deadlines;
        this.handing = handing;
    }

    public void plan(Ask ask, Priority priority, Instant dueAt, List<Long> developerIds, String note) {
        runner.act(ask, TicketAction.PLAN, step -> {
            Ticket ticket = step.ticket;
            List<AppUser> chosen = developers.choose(ticket, developerIds);
            // When it came back from the client, the work of last time is over.
            developers.active(ticket).forEach(work -> work.setEndedAt(step.now));
            developers.flush();
            chosen.forEach(developer -> developers.add(step, developer));
            step.moveTo(TicketStatus.PLANNED);
            deadlines.start(ticket, priority, dueAt, step.actor, step.now, null);
            step.note(Visibility.PM_TEAM, note);
            step.history(Visibility.BOTH, new Texts("Planned the work and set the deadline", null, "Gave the work to the development team",
                    "Gave the work to " + Developers.names(chosen)));
            chosen.forEach(developer -> step.needs(developer, Step.firstName(step.actor) + " gave you " + ticket.getTicketNo(), priority == Priority.CRITICAL));
            step.inform(ticket.getAnalyzer(), "Planned: " + ticket.getTicketNo());
            step.inform(ticket.getSupervisor(), "Planned: " + ticket.getTicketNo());
        });
    }

    public void changeAssignees(Ask ask, List<Long> developerIds) {
        runner.act(ask, TicketAction.CHANGE_ASSIGNEES, step -> {
            Ticket ticket = step.ticket;
            List<AppUser> chosen = developers.choose(ticket, developerIds);
            List<TicketAssignment> before = developers.active(ticket);
            Set<Long> had = new HashSet<>(before.stream().map(work -> work.getDeveloper().getId()).toList());
            Set<Long> wanted = new HashSet<>(chosen.stream().map(AppUser::getId).toList());
            if (had.equals(wanted)) {
                throw broken("These developers have the ticket already.");
            }
            before.stream().filter(work -> !wanted.contains(work.getDeveloper().getId())).forEach(work -> developers.end(step, work));
            List<AppUser> added = chosen.stream().filter(developer -> !had.contains(developer.getId())).toList();
            added.forEach(developer -> developers.add(step, developer));
            developers.updateTicket(step);
            step.history(step.changedForAll(), new Texts("Changed the developer", null, null, "Gave the work to " + Developers.names(chosen)));
            added.forEach(developer -> step.needs(developer, Step.firstName(step.actor) + " gave you " + ticket.getTicketNo(), ticket.getPriority() == Priority.CRITICAL));
            Developers.tellTheOthers(step);
        });
    }

    /** The PM, or the Datasoft Administrator for a general request. */
    public void changeDeadline(Ask ask, Instant dueAt, String reason) {
        runner.act(ask, TicketAction.CHANGE_DEADLINE, step -> {
            Ticket ticket = step.ticket;
            deadlines.move(ticket, dueAt, step.actor, step.now, reason.strip());
            String date = deadlines.dateText(dueAt);
            step.history(Visibility.BOTH, Texts.all("Moved the deadline to " + date + ". Reason: " + reason.strip()));
            String title = "New date for " + ticket.getTicketNo() + ": " + date;
            step.needs(ticket.getSupervisor(), title);
            step.inform(ticket.getAnalyzer(), title);
            developers.active(ticket).forEach(work -> step.inform(work.getDeveloper(), title));
        });
    }

    /** Not for this PM. The work stops and the Analyzer chooses again. */
    public void sendBack(Ask ask, String note) {
        runner.act(ask, TicketAction.PM_SEND_BACK, step -> {
            handing.stopWork(step, null);
            step.ticket.setRoute(TicketRoute.DATASOFT_DEV);
            step.moveTo(TicketStatus.WITH_DATASOFT);
            step.note(Visibility.DATASOFT, note);
            step.history(step.changedForAll(), new Texts("Datasoft checks who solves it", null, "Sent it back to the Analyzer: " + note.strip(), null));
            step.needs(step.ticket.getAnalyzer(), Step.firstName(step.actor) + " sent back " + step.ticket.getTicketNo());
        });
    }

    // ---- check the fix (UC18)

    public void approveFix(Ask ask, String publicNote) {
        runner.act(ask, TicketAction.APPROVE_FIX, step -> {
            handing.solved(step, publicNote);
            step.history(Visibility.BOTH, Texts.all("Approved the fix. The problem is solved"));
            handing.tellSolved(step);
        });
    }

    public void rejectFix(Ask ask, String note, List<Long> developerIds) {
        runner.act(ask, TicketAction.REJECT_FIX, step -> {
            List<TicketAssignment> chosen = developers.active(step.ticket).stream().filter(work -> developerIds.contains(work.getDeveloper().getId())).toList();
            if (chosen.size() != new HashSet<>(developerIds).size()) {
                throw broken("Please choose only developers who work on this ticket.");
            }
            if (chosen.stream().anyMatch(work -> work.getDeveloper().getStatus() != UserStatus.ACTIVE)) {
                throw broken("The account of this developer is turned off. Please change the developer first.");
            }
            chosen.forEach(work -> {
                work.setWorkStatus(WorkStatus.WORKING);
                work.setDoneNote(null);
            });
            developers.updateTicket(step);
            // Developers read it as a note of their PM.
            step.note(Visibility.PM_TEAM, note);
            step.history(Visibility.DATASOFT, new Texts("Asked for more work", null, null, "Asked for more work: " + note.strip()));
            chosen.forEach(work -> step.needs(work.getDeveloper(), "More work needed: " + step.ticket.getTicketNo()));
        });
    }
}
