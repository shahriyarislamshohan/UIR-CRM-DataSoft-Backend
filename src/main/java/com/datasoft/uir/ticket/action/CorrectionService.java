package com.datasoft.uir.ticket.action;

import static com.datasoft.uir.ticket.action.ActionRunner.broken;

import com.datasoft.uir.client.ClientAnalyzerRepository;
import com.datasoft.uir.client.Coverage;
import com.datasoft.uir.client.Coverage.TeamOfClient;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.ticket.action.ActionRunner.Ask;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Gives a ticket to someone else: when a person leaves, or when the Overall Administrator corrects a mistake (5.3). */
@Service
@Transactional
public class CorrectionService {

    /** Who gets the ticket. The new status follows from it, so status and person always fit together. */
    public enum Holder {
        CLIENT_SUPERVISOR,
        ISSUE_ANALYZER,
        PROJECT_MANAGER,
        DATASOFT_ADMIN
    }

    private final ActionRunner runner;
    private final Handing handing;
    private final IntakeService intake;
    private final Coverage coverage;
    private final ClientAnalyzerRepository analyzers;
    private final AppUserRepository users;

    public CorrectionService(ActionRunner runner, Handing handing, IntakeService intake, Coverage coverage, ClientAnalyzerRepository analyzers,
            AppUserRepository users) {
        this.runner = runner;
        this.handing = handing;
        this.intake = intake;
        this.coverage = coverage;
        this.analyzers = analyzers;
        this.users = users;
    }

    public void reassignAnalyzer(Ask ask, long analyzerId) {
        runner.act(ask, TicketAction.REASSIGN_ANALYZER, step -> {
            Ticket ticket = step.ticket;
            AppUser old = ticket.getAnalyzer();
            AppUser next = users.hold(analyzerId).filter(user -> user.getStatus() == UserStatus.ACTIVE && isLinked(ticket, user))
                    .orElseThrow(() -> broken("Please choose an active Analyzer of this client."));
            pass(step, old, next);
            ticket.setAnalyzer(next);
        });
    }

    private boolean isLinked(Ticket ticket, AppUser user) {
        return analyzers.active(ticket.getClient().getId()).stream().anyMatch(one -> one.getId().equals(user.getId()));
    }

    public void reassignPm(Ask ask, long pmId) {
        runner.act(ask, TicketAction.REASSIGN_PM, step -> {
            Ticket ticket = step.ticket;
            AppUser old = ticket.getPm();
            List<TeamOfClient> led = coverage.teams(ticket.getClient().getId(), ticket.getClientProduct().getId()).stream()
                    .filter(team -> team.pmId() == pmId).toList();
            // The same team when possible. The developers go on with their work in any case.
            TeamOfClient team = led.stream().filter(one -> ticket.getTeam() != null && one.teamId() == ticket.getTeam().getId()).findFirst()
                    .or(() -> led.stream().findFirst()).orElseThrow(() -> broken("The PM must lead an active team of this client."));
            AppUser next = handing.giveTo(team, ticket).orElseThrow(() -> broken("This PM is turned off. Please choose someone else."));
            pass(step, old, next);
        });
    }

    private static void pass(Step step, AppUser old, AppUser next) {
        if (next.getId().equals(old.getId())) {
            throw broken("This person has the ticket already.");
        }
        step.waitsAgain();
        step.history(Visibility.DATASOFT, Texts.all("Passed it from " + old.getFullName() + " to " + next.getFullName()));
        step.needs(next, Step.firstName(step.actor) + " gave you " + step.ticket.getTicketNo());
        step.inform(old, step.ticket.getTicketNo() + " is passed to " + next.getFullName());
    }

    /** Correct a mistake. Everything that the new place does not use ends here: deadline, developers, questions and the closing. */
    public void moveTo(Ask ask, Holder holder) {
        runner.act(ask, TicketAction.ADMIN_SET_STATUS, step -> {
            Ticket ticket = step.ticket;
            if (holder != Holder.CLIENT_SUPERVISOR) {
                ApiException problem = intake.whyNot(ticket, ticket.getClientProduct().getId());
                if (problem != null) {
                    throw problem;
                }
            }
            AppUser before = ticket.getRoute() == TicketRoute.INTERNAL ? null : ticket.getAnalyzer();
            handing.stopWork(step, "The ticket was moved: " + ticket.getTicketNo());
            handing.clearTheInside(step);
            if (ticket.getReviewedAt() == null) {
                ticket.setReviewedAt(step.now);
            }
            String title = "The administrator gave you " + ticket.getTicketNo();
            if (holder == Holder.CLIENT_SUPERVISOR) {
                ticket.setRoute(TicketRoute.INTERNAL);
                step.moveTo(TicketStatus.IN_REVIEW);
                step.needs(ticket.getSupervisor(), title);
                step.inform(before, "The client solves it: " + ticket.getTicketNo());
            } else {
                handing.arrive(step);
                switch (holder) {
                    case PROJECT_MANAGER -> handing.giveToPm(step, null, title, false);
                    case DATASOFT_ADMIN -> handing.startGeneral(step, someAdministrator(), title);
                    default -> step.needs(ticket.getAnalyzer(), title);
                }
                step.inform(ticket.getSupervisor(), "With Datasoft: " + ticket.getTicketNo());
                tellAnalyzers(step, before, holder);
            }
            step.history(Visibility.BOTH, Texts.all("Moved the ticket to the " + Role.valueOf(holder.name()).label()));
        });
    }

    private static void tellAnalyzers(Step step, AppUser before, Holder holder) {
        AppUser now = step.ticket.getAnalyzer();
        if (before != null && !before.getId().equals(now.getId())) {
            step.inform(before, step.ticket.getTicketNo() + " is passed to " + now.getFullName());
        }
        if (holder != Holder.ISSUE_ANALYZER) {
            step.inform(now, "The administrator moved " + step.ticket.getTicketNo());
        }
    }

    private AppUser someAdministrator() {
        List<AppUser> all = users.others(0, Role.DATASOFT_ADMIN, null, UserStatus.ACTIVE);
        return all.stream().filter(user -> !handing.isOnLeave(user)).findFirst().or(() -> all.stream().findFirst())
                // Someone could turn this account off at the same moment.
                .flatMap(user -> users.hold(user.getId())).filter(user -> user.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> broken("There is no active Datasoft Administrator."));
    }
}
