package com.datasoft.uir.ticket.action;

import static com.datasoft.uir.ticket.action.ActionRunner.broken;

import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAssignment;
import com.datasoft.uir.ticket.domain.TicketAssignmentRepository;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.WorkStatus;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Who develops a ticket, and what that means for its status. */
@Component
class Developers {

    private final TicketAssignmentRepository assignments;
    private final AppUserRepository users;
    private final JdbcClient jdbc;
    private final EntityManager em;

    Developers(TicketAssignmentRepository assignments, AppUserRepository users, JdbcClient jdbc, EntityManager em) {
        this.assignments = assignments;
        this.users = users;
        this.jdbc = jdbc;
        this.em = em;
    }

    List<TicketAssignment> active(Ticket ticket) {
        return assignments.active(ticket.getId());
    }

    /** Checks the people for this ticket. Someone who works on it already may stay, also after leaving the team. */
    List<AppUser> choose(Ticket ticket, List<Long> ids) {
        List<Long> known = active(ticket).stream().map(work -> work.getDeveloper().getId()).toList();
        return new TreeSet<>(ids).stream().map(id -> users.hold(id)
                .filter(user -> user.getRole() == Role.DEVELOPER && user.getStatus() == UserStatus.ACTIVE && (known.contains(id) || isInTeam(ticket, id)))
                .orElseThrow(() -> broken("Please choose only active developers of this team."))).toList();
    }

    private boolean isInTeam(Ticket ticket, long id) {
        return ticket.getTeam() != null && jdbc.sql("SELECT COUNT(*) FROM team_member WHERE team_id = ? AND developer_id = ?")
                .params(ticket.getTeam().getId(), id).query(Integer.class).single() == 1;
    }

    void add(Step step, AppUser developer) {
        TicketAssignment work = new TicketAssignment();
        work.setTicket(step.ticket);
        work.setDeveloper(developer);
        work.setAssignedBy(step.actor);
        work.setAssignedAt(step.now);
        em.persist(work);
    }

    void end(Step step, TicketAssignment work) {
        work.setEndedAt(step.now);
        step.inform(work.getDeveloper(), "You do not have to work on this any more: " + step.ticket.getTicketNo());
    }

    void endAll(Step step) {
        active(step.ticket).forEach(work -> end(step, work));
    }

    /** Before the same person gets the ticket again: the database allows only one open row for each. */
    void flush() {
        em.flush();
    }

    /** After every change of the work: the status of the ticket and its reason follow the developers (5.7). */
    void updateTicket(Step step) {
        Ticket ticket = step.ticket;
        List<TicketAssignment> all = active(ticket);
        Progress progress = Progress.of(all.stream().map(TicketAssignment::getWorkStatus).toList());
        ticket.setHoldReasonCode(progress.status() != TicketStatus.ON_HOLD ? null
                : all.stream().filter(work -> work.getWorkStatus() == WorkStatus.PENDING).findFirst().orElseThrow().getPendingReasonCode());
        if (progress.status() != ticket.getStatus() || progress.pmMustCheck() != ticket.isPmCheckPending()) {
            ticket.setPmCheckPending(progress.pmMustCheck());
            step.moveTo(progress.status());
        }
    }

    /** Without any name: the client and the Analyzer learn only the status of the ticket (4.4). */
    static void tellTheOthers(Step step) {
        Ticket ticket = step.ticket;
        if (!step.statusChanged()) {
            return;
        }
        if (ticket.getStatus() == TicketStatus.IN_PROGRESS) {
            step.inform(ticket.getAnalyzer(), "In Progress: " + ticket.getTicketNo());
            step.inform(ticket.getSupervisor(), "In Progress: " + ticket.getTicketNo());
            step.inform(ticket.getReporter(), "Work has started: " + ticket.getTicketNo());
        } else if (ticket.getStatus() == TicketStatus.PLANNED) {
            step.inform(ticket.getAnalyzer(), "Planned: " + ticket.getTicketNo());
            step.inform(ticket.getSupervisor(), "Planned: " + ticket.getTicketNo());
        } else if (ticket.getStatus() == TicketStatus.ON_HOLD) {
            step.inform(ticket.getAnalyzer(), "On Hold: " + ticket.getTicketNo());
            step.inform(ticket.getSupervisor(), "On Hold: " + ticket.getTicketNo());
        }
    }

    static String names(List<AppUser> developers) {
        return developers.stream().map(AppUser::getFullName).collect(Collectors.joining(" and "));
    }
}
