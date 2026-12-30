package com.datasoft.uir.ticket.action;

import com.datasoft.uir.client.Coverage;
import com.datasoft.uir.client.Coverage.TeamOfClient;
import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.team.ProjectTeam;
import com.datasoft.uir.ticket.domain.InfoRequestKind;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAssignmentRepository;
import com.datasoft.uir.ticket.domain.TicketInfoRequestRepository;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Moves a ticket between the client and Datasoft. Every way that does this clears and sets the same things (5.1). */
@Component
class Handing {

    private final TicketAssignmentRepository assignments;
    private final TicketInfoRequestRepository questions;
    private final Coverage coverage;
    private final AppUserRepository users;
    private final DeadlineService deadlines;
    private final EntityManager em;

    Handing(TicketAssignmentRepository assignments, TicketInfoRequestRepository questions, Coverage coverage, AppUserRepository users,
            DeadlineService deadlines, EntityManager em) {
        this.assignments = assignments;
        this.questions = questions;
        this.coverage = coverage;
        this.users = users;
        this.deadlines = deadlines;
        this.em = em;
    }

    static void clearDatasoftPeople(Ticket ticket) {
        ticket.setTeam(null);
        ticket.setPm(null);
        ticket.setGeneralAdmin(null);
        ticket.setPmCheckPending(false);
    }

    /** The PM of this team gets it. Empty when the PM was turned off a moment ago. */
    Optional<AppUser> giveTo(TeamOfClient team, Ticket ticket) {
        Optional<AppUser> pm = users.hold(team.pmId());
        pm.ifPresent(found -> {
            ticket.setPm(found);
            ticket.setTeam(em.getReference(ProjectTeam.class, team.teamId()));
        });
        return pm;
    }

    /**
     * wanted gets it when they are active and lead a team of this client, or else the PM of the product. When there is nobody, the
     * Analyzer must choose. wanted can be null.
     */
    void giveToPm(Step step, AppUser wanted, String title, boolean urgent) {
        Ticket ticket = step.ticket;
        List<TeamOfClient> teams = coverage.teams(ticket.getClient().getId(), ticket.getClientProduct().getId());
        clearDatasoftPeople(ticket);
        AppUser pm = teams.stream().filter(team -> wanted != null && team.pmId() == wanted.getId()).findFirst()
                .or(() -> teams.stream().filter(TeamOfClient::coversProduct).findFirst()).flatMap(team -> giveTo(team, ticket)).orElse(null);
        if (pm == null) {
            step.needs(ticket.getAnalyzer(), "Please choose a PM: " + ticket.getTicketNo(), urgent);
        } else {
            step.needs(pm, title, urgent);
        }
    }

    /** The work at Datasoft stops, wherever it is, and the supervisor chooses again. */
    void backToTheClient(Step step) {
        Ticket ticket = step.ticket;
        step.inform(ticket.getPm(), "The client solves it: " + ticket.getTicketNo());
        step.inform(ticket.getGeneralAdmin(), "The client solves it: " + ticket.getTicketNo());
        assignments.active(ticket.getId()).forEach(work -> {
            work.setEndedAt(step.now);
            step.inform(work.getDeveloper(), "You do not have to work on this any more: " + ticket.getTicketNo());
        });
        questions.open(ticket.getId(), InfoRequestKind.CLIENT).ifPresent(row -> row.setAnsweredAt(step.now));
        deadlines.cancel(ticket, step.now);
        clearDatasoftPeople(ticket);
        ticket.setStatusBeforeWait(null);
        ticket.setHoldReasonCode(null);
        ticket.setRoute(TicketRoute.INTERNAL);
        step.moveTo(TicketStatus.IN_REVIEW);
    }
}
