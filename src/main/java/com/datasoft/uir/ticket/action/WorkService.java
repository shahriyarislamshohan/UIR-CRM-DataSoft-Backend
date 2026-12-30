package com.datasoft.uir.ticket.action;

import static com.datasoft.uir.ticket.action.ActionRunner.broken;

import com.datasoft.uir.chat.ChatChannel;
import com.datasoft.uir.chat.ChatMessage;
import com.datasoft.uir.ticket.action.ActionRunner.Ask;
import com.datasoft.uir.ticket.domain.HoldReason;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketAssignment;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.ticket.domain.WorkStatus;
import com.datasoft.uir.user.AppUser;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The work of a developer (UC15), and what everyone else learns from it (UC17). */
@Service
@Transactional
public class WorkService {

    private final ActionRunner runner;
    private final Developers developers;
    private final EntityManager em;

    public WorkService(ActionRunner runner, Developers developers, EntityManager em) {
        this.runner = runner;
        this.developers = developers;
        this.em = em;
    }

    /** developerId is only for the Overall Administrator, when more than one developer works on it. */
    public void setStatus(Ask ask, WorkStatus status, HoldReason reason, String note, Long developerId) {
        String text = note == null || note.isBlank() ? null : note.strip();
        runner.act(ask, TicketAction.SET_WORK_STATUS, step -> {
            TicketAssignment work = work(step, developerId);
            String name = Step.firstName(work.getDeveloper());
            Ticket ticket = step.ticket;
            boolean checked = ticket.isPmCheckPending();
            work.setPendingReasonCode(null);
            work.setPendingNote(null);
            switch (status) {
                case WORKING -> {
                    if (work.getWorkStatus() == WorkStatus.WORKING) {
                        throw broken("This is the status already.");
                    }
                    work.setWorkStatus(status);
                    work.setDoneNote(null);
                    developers.updateTicket(step);
                    step.history(step.changedForAll(), Texts.all("Started working"));
                    step.inform(ticket.getPm(), name + " is working on " + ticket.getTicketNo());
                }
                case PENDING -> {
                    if (reason == null) {
                        throw broken("Please choose a reason that everyone sees.");
                    }
                    needed(text, "Please write a note for the PM.");
                    work.setWorkStatus(status);
                    work.setDoneNote(null);
                    work.setPendingReasonCode(reason);
                    work.setPendingNote(text);
                    developers.updateTicket(step);
                    String said = "Put the work on hold: " + reason.text();
                    step.history(ticket.getStatus() == TicketStatus.ON_HOLD ? Visibility.BOTH : Visibility.DATASOFT,
                            new Texts(said, null, null, said + ". Note for the PM: " + text));
                    step.needs(ticket.getPm(), "Pending: " + ticket.getTicketNo());
                }
                case DONE -> {
                    needed(text, "Please write what you changed.");
                    work.setWorkStatus(status);
                    work.setDoneNote(text);
                    developers.updateTicket(step);
                    step.history(ticket.isPmCheckPending() && !checked ? Visibility.BOTH : step.changedForAll(),
                            new Texts("Marked the work as Done", null, null, "Marked the work as Done. What changed: " + text));
                    step.needs(ticket.getPm(), name + " finished " + ticket.getTicketNo());
                }
                case TODO -> throw broken("Please choose Working, Pending or Done.");
            }
            tellTheOthers(step);
        });
    }

    /** Without any name: the client and the Analyzer learn only the status of the ticket (4.4). */
    private static void tellTheOthers(Step step) {
        Ticket ticket = step.ticket;
        if (!step.statusChanged()) {
            return;
        }
        if (ticket.getStatus() == TicketStatus.IN_PROGRESS) {
            step.inform(ticket.getAnalyzer(), "In Progress: " + ticket.getTicketNo());
            step.inform(ticket.getSupervisor(), "In Progress: " + ticket.getTicketNo());
            step.inform(ticket.getReporter(), "Work has started: " + ticket.getTicketNo());
        } else if (ticket.getStatus() == TicketStatus.ON_HOLD) {
            step.inform(ticket.getAnalyzer(), "On Hold: " + ticket.getTicketNo());
            step.inform(ticket.getSupervisor(), "On Hold: " + ticket.getTicketNo());
        }
    }

    private static void needed(String text, String problem) {
        if (text == null) {
            throw broken(problem);
        }
    }

    private TicketAssignment work(Step step, Long developerId) {
        List<TicketAssignment> all = developers.active(step.ticket);
        if (step.reader.isOverallAdmin()) {
            return all.stream().filter(work -> developerId == null ? all.size() == 1 : work.getDeveloper().getId().equals(developerId)).findFirst()
                    .orElseThrow(() -> broken("Please choose a developer who works on this ticket."));
        }
        // The own work comes first. Someone who stands in for a colleague may have both.
        return all.stream().filter(work -> work.getDeveloper().getId().equals(step.actor.getId())).findFirst()
                .or(() -> all.stream().filter(work -> step.reader.is(work.getDeveloper())).findFirst()).orElseThrow();
    }

    /** The PM reads it in the chat with the developers, and in the history. */
    public void askForHelp(Ask ask, String text) {
        runner.act(ask, TicketAction.ASK_PM_FOR_HELP, step -> {
            ChatMessage message = new ChatMessage();
            message.setTicket(step.ticket);
            message.setChannel(ChatChannel.PM_DEVELOPER);
            message.setSender(step.actor);
            message.setClientMsgId(UUID.randomUUID().toString());
            message.setBody(text.strip());
            message.setCreatedAt(step.now);
            em.persist(message);
            step.history(Visibility.PM_TEAM, new Texts("Asked the PM for help", null, null, "Asked the PM for help: " + text.strip()));
            AppUser pm = step.ticket.getPm();
            step.needs(pm, Step.firstName(step.actor) + " needs help: " + step.ticket.getTicketNo());
        });
    }
}
