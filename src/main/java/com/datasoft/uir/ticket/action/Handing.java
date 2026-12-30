package com.datasoft.uir.ticket.action;

import static com.datasoft.uir.ticket.action.ActionRunner.broken;

import com.datasoft.uir.client.Coverage;
import com.datasoft.uir.client.Coverage.TeamOfClient;
import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.team.ProjectTeam;
import com.datasoft.uir.ticket.domain.InfoRequestKind;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketInfoRequestRepository;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Moves a ticket between the client and Datasoft. Every way that does this clears and sets the same things (5.1). */
@Component
class Handing {

    private final Developers developers;
    private final Backups backups;
    private final TicketInfoRequestRepository questions;
    private final Coverage coverage;
    private final AppUserRepository users;
    private final DeadlineService deadlines;
    private final EntityManager em;

    Handing(Developers developers, Backups backups, TicketInfoRequestRepository questions, Coverage coverage, AppUserRepository users,
            DeadlineService deadlines, EntityManager em) {
        this.developers = developers;
        this.backups = backups;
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
        stopWork(step, "The client solves it: " + step.ticket.getTicketNo());
        step.ticket.setRoute(TicketRoute.INTERNAL);
        step.moveTo(TicketStatus.IN_REVIEW);
    }

    /** Nobody at Datasoft works on it any more, and the deadline does not count. title is for the PM or administrator who had it, or null. */
    void stopWork(Step step, String title) {
        Ticket ticket = step.ticket;
        if (title != null) {
            step.inform(ticket.getPm(), title);
            step.inform(ticket.getGeneralAdmin(), title);
        }
        developers.endAll(step);
        questions.open(ticket.getId(), InfoRequestKind.CLIENT).ifPresent(row -> row.setAnsweredAt(step.now));
        deadlines.cancel(ticket, step.now);
        clearDatasoftPeople(ticket);
        ticket.setStatusBeforeWait(null);
        ticket.setHoldReasonCode(null);
    }

    /** Before the Overall Administrator moves a ticket: nothing from the work inside the office, or from an old solution, may stay. */
    void clearTheInside(Step step) {
        Ticket ticket = step.ticket;
        step.inform(ticket.getInternalSolver(), "You do not have to work on this any more: " + ticket.getTicketNo());
        questions.open(ticket.getId(), InfoRequestKind.REPORTER).ifPresent(row -> row.setAnsweredAt(step.now));
        ticket.setInternalSolver(null);
        ticket.setInternalStartedAt(null);
        ticket.setHoldReasonText(null);
        ticket.setSolutionNote(null);
        ticket.setSolvedAt(null);
        ticket.setReporterFeedback(null);
        ticket.setCloseRemindAt(null);
        ticket.setAutoCloseAt(null);
    }

    /** The ticket is with the Analyzer of the client. The caller checked that Datasoft can take it (5.4). */
    void arrive(Step step) {
        Ticket ticket = step.ticket;
        // It was at Datasoft already, so the day of arrival and the Analyzer stay, also when it was given to another one.
        boolean known = ticket.getRoute() != TicketRoute.INTERNAL && ticket.getSentToDatasoftAt() != null;
        AppUser analyzer = known ? stillAnalyzer(ticket).orElseGet(() -> mainAnalyzer(ticket)) : mainAnalyzer(ticket);
        ticket.setRoute(TicketRoute.DATASOFT_DEV);
        step.moveTo(TicketStatus.WITH_DATASOFT);
        if (!known) {
            ticket.setSentToDatasoftAt(step.now);
        }
        ticket.setAnalyzer(analyzer);
        clearDatasoftPeople(ticket);
        // Work from inside the office is private, also when the ticket comes to Datasoft later (4.4).
        deadlines.cancel(ticket, step.now);
        ticket.setSolutionNote(null);
    }

    private Optional<AppUser> stillAnalyzer(Ticket ticket) {
        return coverage.analyzers(ticket.getClient().getId()).stream().filter(one -> one.getId().equals(ticket.getAnalyzer().getId())).findFirst()
                .flatMap(one -> users.hold(one.getId()));
    }

    private AppUser mainAnalyzer(Ticket ticket) {
        AppUser main = coverage.mainAnalyzer(ticket.getClient().getId()).orElseThrow();
        long id = users.backupOnLeave(main.getId(), backups.today()).orElse(main).getId();
        return users.hold(id).orElseThrow(() -> broken("The Analyzer was turned off a moment ago. Please try again."));
    }

    /** A request without coding. UIR fills in the deadline. */
    void startGeneral(Step step, AppUser admin, String title) {
        Ticket ticket = step.ticket;
        ticket.setGeneralAdmin(admin);
        ticket.setRoute(TicketRoute.DATASOFT_GENERAL);
        step.moveTo(TicketStatus.PLANNED);
        // Nobody picks a date here, so LOW gets the time of NORMAL (5.3).
        Priority priority = ticket.getReportedUrgency() == Priority.LOW ? Priority.NORMAL : ticket.getReportedUrgency();
        deadlines.start(ticket, priority, null, step.actor, step.now, null);
        step.needs(admin, title, priority == Priority.CRITICAL);
    }

    AppUser someAdministrator() {
        List<AppUser> all = users.others(0, Role.DATASOFT_ADMIN, null, UserStatus.ACTIVE);
        return all.stream().filter(user -> !users.isOnLeave(user.getId(), backups.today())).findFirst().or(() -> all.stream().findFirst())
                // Someone could turn this account off at the same moment.
                .flatMap(user -> users.hold(user.getId())).filter(user -> user.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> broken("There is no active Datasoft Administrator."));
    }

    /** Holds the account, so nobody can turn it off before the ticket is saved. Empty when it is off already, or null. */
    Optional<AppUser> stillActive(AppUser user) {
        return user == null ? Optional.empty() : users.hold(user.getId()).filter(found -> found.getStatus() == UserStatus.ACTIVE);
    }

    /** When someone was turned off, only their open tickets got a new person. A closed ticket can come back later. */
    void needsAnalyzer(Ticket ticket) {
        if (stillAnalyzer(ticket).isEmpty() && coverage.mainAnalyzer(ticket.getClient().getId()).isPresent()) {
            ticket.setAnalyzer(mainAnalyzer(ticket));
        }
    }

    /** The work is done, and the client must check it. The same for both sides. */
    void solved(Step step, String note) {
        Ticket ticket = step.ticket;
        step.moveTo(TicketStatus.SOLVED);
        ticket.setPmCheckPending(false);
        ticket.setHoldReasonCode(null);
        ticket.setHoldReasonText(null);
        ticket.setSolutionNote(note.strip());
        ticket.setSolvedAt(step.now);
        ticket.setReporterFeedback(null);
        deadlines.finish(ticket, step.now);
        deadlines.startClosing(ticket, step.now);
    }

    /** After Datasoft solved it. */
    void tellSolved(Step step) {
        Ticket ticket = step.ticket;
        step.needs(ticket.getReporter(), "Please check the fix: " + ticket.getTicketNo());
        step.needs(ticket.getSupervisor(), "Solved: " + ticket.getTicketNo());
        step.inform(ticket.getAnalyzer(), "Solved: " + ticket.getTicketNo());
        developers.active(ticket).forEach(work -> step.inform(work.getDeveloper(), "Solved: " + ticket.getTicketNo()));
    }
}
