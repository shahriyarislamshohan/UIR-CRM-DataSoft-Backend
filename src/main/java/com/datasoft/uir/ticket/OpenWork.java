package com.datasoft.uir.ticket;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.live.Live;
import com.datasoft.uir.notification.NotificationLevel;
import com.datasoft.uir.notification.NotificationType;
import com.datasoft.uir.notification.Notifier;
import com.datasoft.uir.ticket.action.Texts;
import com.datasoft.uir.ticket.domain.ActorRole;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketEvent;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import jakarta.persistence.EntityManager;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The open tickets of one person, for turning off an account (8.3). Changes who has a ticket, never its status. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class OpenWork {

    private static final int SHOWN = 4;

    public record OpenTicket(@NotNull String ticketNo, @NotNull String title, Instant dueAt) {
    }

    public record OpenTicketsOfPm(@NotNull String pmName, int openTickets) {
    }

    private final Notifier notifier;
    private final Live live;
    private final EntityManager em;
    private final Clock clock;

    public OpenWork(Notifier notifier, Live live, EntityManager em, Clock clock) {
        this.notifier = notifier;
        this.live = live;
        this.em = em;
        this.clock = clock;
    }

    /** What "their ticket" means for each role. Root Users and Client Administrators have no work of their own. */
    private static String theirs(Role role) {
        return switch (role) {
            case CLIENT_SUPERVISOR -> "(t.supervisor.id = :user OR t.internalSolver.id = :user)";
            case INTERNAL_SOLVER -> "t.internalSolver.id = :user";
            case ISSUE_ANALYZER -> "t.analyzer.id = :user";
            case PROJECT_MANAGER -> "t.pm.id = :user";
            case DATASOFT_ADMIN -> "t.generalAdmin.id = :user";
            case DEVELOPER -> "EXISTS (SELECT 1 FROM TicketAssignment a WHERE a.ticket.id = t.id AND a.developer.id = :user AND a.endedAt IS NULL)";
            case ROOT_USER, CLIENT_ADMIN, OVERALL_ADMIN -> "1 = 0 AND t.id = :user";
        };
    }

    private static String openTickets(Role role) {
        return " FROM Ticket t WHERE t.status <> 'CLOSED' AND " + theirs(role);
    }

    public int count(AppUser user) {
        return em.createQuery("SELECT COUNT(t)" + openTickets(user.getRole()), Long.class).setParameter("user", user.getId())
                .getSingleResult().intValue();
    }

    /** The first few titles. Never for a developer: nobody except the PM may know who works on what (4.2, rule 9). */
    public List<OpenTicket> list(AppUser user) {
        if (user.getRole() == Role.DEVELOPER) {
            throw new IllegalArgumentException("The tickets of a developer are never listed");
        }
        return em.createQuery("SELECT t" + openTickets(user.getRole()) + " ORDER BY t.dueAt, t.id", Ticket.class)
                .setParameter("user", user.getId()).setMaxResults(SHOWN).getResultList().stream()
                .map(ticket -> new OpenTicket(ticket.getTicketNo(), ticket.getTitle(), ticket.getDueAt())).toList();
    }

    public List<OpenTicketsOfPm> countByPm(long developerId) {
        return em.createQuery("""
                SELECT p.fullName, COUNT(DISTINCT t) FROM TicketAssignment a JOIN a.ticket t JOIN t.pm p
                WHERE a.developer.id = :user AND a.endedAt IS NULL AND t.status <> 'CLOSED'
                GROUP BY p.id, p.fullName ORDER BY p.fullName""", Object[].class)
                .setParameter("user", developerId).getResultList().stream()
                .map(row -> new OpenTicketsOfPm((String) row[0], ((Long) row[1]).intValue())).toList();
    }

    /** The tickets of a developer are not given to anyone here. Each PM chooses, so each PM must know it. */
    public void tellPms(AppUser developer, CurrentUser by) {
        em.createQuery("SELECT t" + openTickets(Role.DEVELOPER), Ticket.class).setParameter("user", developer.getId()).getResultList().stream()
                .filter(ticket -> ticket.getStatus() != TicketStatus.SOLVED)
                .forEach(ticket -> notifier.tell(ticket.getPm(), by.id(), NotificationType.NEEDS_ME, NotificationLevel.IMPORTANT, ticket,
                        "Please choose another developer: " + ticket.getTicketNo(), "The account of " + developer.getFullName() + " was turned off."));
    }

    /** Gives all open tickets to another person of the same role and writes it in the history of each ticket. */
    public void handOver(AppUser from, AppUser to, CurrentUser by) {
        List<Ticket> tickets = em.createQuery("SELECT t" + openTickets(from.getRole()), Ticket.class)
                .setParameter("user", from.getId()).getResultList();
        AppUser actor = em.getReference(AppUser.class, by.id());
        for (Ticket ticket : tickets) {
            TicketAction action = move(ticket, from, to);
            live.ticketChanged(ticket.getTicketNo());
            // The new person gets the full time to check it, and an own reminder.
            ticket.setWaitingSince(clock.instant());
            ticket.setIdleRemindedAt(null);
            notifier.tell(to, by.id(), NotificationType.NEEDS_ME, NotificationLevel.IMPORTANT, ticket, "You take over " + ticket.getTicketNo(), ticket.getTitle());
            Visibility visibility = from.getClient() == null ? Visibility.DATASOFT : Visibility.CLIENT;
            String text = "Passed it to " + to.getFullName() + ", because the account of " + from.getFullName() + " was turned off";
            boolean ofClient = visibility == Visibility.CLIENT;
            Texts texts = new Texts("Passed it to another person", ofClient ? text : null, ofClient ? null : text, null);
            em.persist(new TicketEvent(ticket, action, ticket.getStatus(), ticket.getStatus(), actor, ActorRole.of(by.role()), visibility,
                    texts.everyone(), texts.privateDetail(null),
                    by.role() == Role.OVERALL_ADMIN, clock.instant()));
        }
    }

    private static TicketAction move(Ticket ticket, AppUser from, AppUser to) {
        return switch (from.getRole()) {
            case CLIENT_SUPERVISOR -> {
                if (ticket.getSupervisor().getId().equals(from.getId())) {
                    ticket.setSupervisor(to);
                }
                if (ticket.getInternalSolver() != null && ticket.getInternalSolver().getId().equals(from.getId())) {
                    ticket.setInternalSolver(to);
                }
                yield TicketAction.REASSIGN_SUPERVISOR;
            }
            case INTERNAL_SOLVER -> {
                ticket.setInternalSolver(to);
                yield TicketAction.ASSIGN_SOLVER;
            }
            case ISSUE_ANALYZER -> {
                ticket.setAnalyzer(to);
                yield TicketAction.REASSIGN_ANALYZER;
            }
            case PROJECT_MANAGER -> {
                ticket.setPm(to);
                yield TicketAction.REASSIGN_PM;
            }
            case DATASOFT_ADMIN -> {
                ticket.setGeneralAdmin(to);
                yield TicketAction.ROUTE_TO_GENERAL;
            }
            default -> throw new IllegalArgumentException("The work of this role is not given to one person");
        };
    }
}
