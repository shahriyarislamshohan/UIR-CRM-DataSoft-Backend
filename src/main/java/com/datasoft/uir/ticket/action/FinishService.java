package com.datasoft.uir.ticket.action;

import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.dispute.ProblemOwner;
import com.datasoft.uir.dispute.TicketDisputeRepository;
import com.datasoft.uir.ticket.action.ActionRunner.Ask;
import com.datasoft.uir.ticket.domain.CloseReason;
import com.datasoft.uir.ticket.domain.ReporterFeedback;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketRating;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** After the problem is solved: the answer of the Root User, closing, stars and opening again (UC18, UC19 and 5.6). */
@Service
@Transactional
public class FinishService {

    private final ActionRunner runner;
    private final Handing handing;
    private final Developers developers;
    private final DeadlineService deadlines;
    private final AppUserRepository users;
    private final SettingsService settings;
    private final TicketDisputeRepository disputes;
    private final EntityManager em;

    public FinishService(ActionRunner runner, Handing handing, Developers developers, DeadlineService deadlines, AppUserRepository users,
            SettingsService settings, TicketDisputeRepository disputes, EntityManager em) {
        this.runner = runner;
        this.handing = handing;
        this.developers = developers;
        this.deadlines = deadlines;
        this.users = users;
        this.settings = settings;
        this.disputes = disputes;
        this.em = em;
    }

    public void works(Ask ask) {
        runner.act(ask, TicketAction.FEEDBACK_WORKS, step -> {
            step.ticket.setReporterFeedback(ReporterFeedback.WORKS);
            step.history(readers(step.ticket), Texts.all("Said it works"));
            step.needs(step.ticket.getSupervisor(), step.actorFirstName() + " says it works: " + step.ticket.getTicketNo());
        });
    }

    public void stillNotWorking(Ask ask, String reason) {
        runner.act(ask, TicketAction.FEEDBACK_NOT_WORKING, step -> {
            Visibility readers = readers(step.ticket);
            goBack(step, "Still not working: ");
            step.history(readers, Texts.all("Said it still does not work: " + reason.strip()));
        });
    }

    public void confirmClose(Ask ask) {
        runner.act(ask, TicketAction.CONFIRM_CLOSE, step -> {
            Ticket ticket = step.ticket;
            step.moveTo(TicketStatus.CLOSED);
            close(ticket, CloseReason.CONFIRMED, step.now);
            step.history(readers(ticket), Texts.all("Confirmed and closed the ticket"));
            step.inform(ticket.getReporter(), "Closed: " + ticket.getTicketNo() + ". How was the help?");
            if (ticket.getRoute() != TicketRoute.INTERNAL) {
                step.inform(ticket.getAnalyzer(), "Closed by the client: " + ticket.getTicketNo());
            }
        });
    }

    static void close(Ticket ticket, CloseReason reason, Instant now) {
        ticket.setCloseReason(reason);
        ticket.setClosedAt(now);
        ticket.setCloseRemindAt(null);
        ticket.setAutoCloseAt(null);
    }

    public void rate(Ask ask, int stars, String comment) {
        runner.act(ask, TicketAction.RATE, step -> {
            String text = comment == null || comment.isBlank() ? null : comment.strip();
            TicketRating rating = new TicketRating();
            rating.setTicketId(step.ticket.getId());
            rating.setStars(stars);
            rating.setComment(text);
            rating.setRatedBy(step.actor);
            rating.setRatedAt(step.now);
            em.persist(rating);
            step.history(readers(step.ticket), Texts.all("Gave " + stars + (stars == 1 ? " star" : " stars") + (text == null ? "" : ": " + text)));
        });
    }

    public void reopen(Ask ask, String reason) {
        runner.act(ask, TicketAction.REOPEN, step -> {
            Ticket ticket = step.ticket;
            Visibility readers = readers(ticket);
            ticket.setReopenCount(ticket.getReopenCount() + 1);
            goBack(step, "Reopened: ");
            step.history(readers, Texts.all("Reopened it: " + reason.strip()));
            if (ticket.getReopenCount() > settings.number(Setting.REOPEN_ALERT_AFTER)) {
                alert(ticket).forEach(user -> step.needs(user, "Reopened more than " + settings.number(Setting.REOPEN_ALERT_AFTER) + " times: " + ticket.getTicketNo()));
            }
        });
    }

    /** The real cause may not be fixed. Datasoft hears it only when it knows the ticket (4.2, rule 4). */
    private List<AppUser> alert(Ticket ticket) {
        List<AppUser> people = new ArrayList<>(users.others(0, Role.CLIENT_ADMIN, ticket.getClient().getId(), UserStatus.ACTIVE));
        if (ticket.getSentToDatasoftAt() != null) {
            people.addAll(users.others(0, Role.DATASOFT_ADMIN, null, UserStatus.ACTIVE));
            people.add(ticket.getPm());
        }
        return people;
    }

    /** Work inside the office is private, also when the ticket goes to Datasoft later (4.4). */
    static Visibility readers(Ticket ticket) {
        return ticket.getRoute() == TicketRoute.INTERNAL ? Visibility.CLIENT : Visibility.BOTH;
    }

    private void toTheSupervisor(Step step, String title) {
        Ticket ticket = step.ticket;
        handing.stillActive(ticket.getSupervisor()).ifPresentOrElse(supervisor -> step.needs(supervisor, title),
                () -> users.others(0, Role.CLIENT_ADMIN, ticket.getClient().getId(), UserStatus.ACTIVE)
                        .forEach(admin -> step.needs(admin, "Please choose a supervisor: " + ticket.getTicketNo())));
    }

    /** To the side that solved it last (5.6). A rejected ticket never left the office, so it goes to the supervisor. */
    private void goBack(Step step, String text) {
        Ticket ticket = step.ticket;
        String title = text + ticket.getTicketNo();
        ticket.setSolvedAt(null);
        ticket.setReporterFeedback(null);
        ticket.setCloseRemindAt(null);
        ticket.setAutoCloseAt(null);
        ticket.setCloseReason(null);
        ticket.setClosedAt(null);
        // The old deadline is over already. This clears the priority, because it is planned again.
        deadlines.cancel(ticket, step.now);
        boolean clientSolvesIt = disputes.ofTicket(ticket.getId()).filter(dispute -> dispute.getFinalOwner() == ProblemOwner.CLIENT).isPresent();
        if (clientSolvesIt && ticket.getRoute() != TicketRoute.INTERNAL) {
            // The decision of both administrators counts more than who solved it last (5.4 and 5.5).
            handing.backToTheClient(step);
            toTheSupervisor(step, title);
            step.inform(ticket.getAnalyzer(), title);
            return;
        }
        if (ticket.getRoute() != TicketRoute.INTERNAL) {
            handing.needsAnalyzer(ticket);
        }
        switch (ticket.getRoute()) {
            case INTERNAL -> {
                ticket.setInternalSolver(null);
                ticket.setInternalStartedAt(null);
                step.moveTo(TicketStatus.IN_REVIEW);
                toTheSupervisor(step, title);
            }
            case DATASOFT_DEV -> {
                // The PM plans it again, maybe with other developers.
                developers.active(ticket).forEach(work -> work.setEndedAt(step.now));
                step.moveTo(TicketStatus.WITH_DATASOFT);
                handing.stillActive(ticket.getPm()).ifPresentOrElse(pm -> step.needs(pm, title), () -> handing.giveToPm(step, null, title, false));
            }
            case DATASOFT_GENERAL -> handing.startGeneral(step, handing.stillActive(ticket.getGeneralAdmin()).orElseGet(handing::someAdministrator), title);
        }
        if (ticket.getRoute() != TicketRoute.INTERNAL) {
            step.inform(ticket.getSupervisor(), title);
            step.inform(ticket.getAnalyzer(), title);
        }
        // Nobody learns here who said it: the reason is in the history.
        if (step.reader.role() != Role.ROOT_USER) {
            step.inform(ticket.getReporter(), title);
        }
    }
}
