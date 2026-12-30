package com.datasoft.uir.chat;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.dispute.TicketDispute;
import com.datasoft.uir.dispute.TicketDisputeRepository;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.access.TicketAccess;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAssignment;
import com.datasoft.uir.ticket.domain.TicketAssignmentRepository;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who is in which chat (11.1). It is worked out from the ticket every time, so a person who leaves the ticket loses the chat, and a new
 * one can read it. Lists and single chats use the same condition.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class ChatAccess {

    private static final String SENT = "t.sentToDatasoftAt IS NOT NULL AND ";

    private final TicketAccess access;
    private final TicketAssignmentRepository assignments;
    private final TicketDisputeRepository disputes;
    private final EntityManager em;

    public ChatAccess(TicketAccess access, TicketAssignmentRepository assignments, TicketDisputeRepository disputes, EntityManager em) {
        this.access = access;
        this.assignments = assignments;
        this.disputes = disputes;
        this.em = em;
    }

    /** A condition for the ticket "t", or null when this role is never in this chat. Administrators are in no chat. */
    private static String where(ChatChannel channel, Role role) {
        return switch (channel) {
            case REPORTER_SUPERVISOR -> switch (role) {
                case ROOT_USER -> "t.reporter.id IN :acting";
                case CLIENT_SUPERVISOR -> "t.supervisor.id IN :acting";
                default -> null;
            };
            // A supervisor who solves it alone has nobody to talk to. After a change of the supervisor, the old one can still be the solver.
            case SUPERVISOR_SOLVER -> switch (role) {
                case CLIENT_SUPERVISOR -> "(t.supervisor.id IN :acting OR (t.internalSolver.id IN :acting AND t.internalSolver.id <> t.supervisor.id))";
                case INTERNAL_SOLVER -> "t.internalSolver.id IN :acting";
                default -> null;
            };
            case CLIENT_DATASOFT -> switch (role) {
                case CLIENT_SUPERVISOR -> SENT + "t.supervisor.id IN :acting";
                case ISSUE_ANALYZER -> SENT + "t.analyzer.id IN :acting";
                default -> null;
            };
            case ANALYZER_PM -> switch (role) {
                case ISSUE_ANALYZER -> SENT + "t.analyzer.id IN :acting";
                case PROJECT_MANAGER -> SENT + "(t.pm.id IN :acting OR EXISTS (SELECT 1 FROM TicketDispute d WHERE d.ticket.id = t.id AND d.recheckPm.id IN :acting))";
                default -> null;
            };
            case PM_DEVELOPER -> switch (role) {
                case PROJECT_MANAGER -> SENT + "t.pm.id IN :acting";
                case DEVELOPER -> SENT + "EXISTS (SELECT 1 FROM TicketAssignment w WHERE w.ticket.id = t.id AND w.developer.id IN :acting AND w.endedAt IS NULL)";
                default -> null;
            };
        };
    }

    /** For lists: a condition for the message "m" of the ticket "t". Empty when this role has no chats. The rule for tickets counts too, as a second wall. */
    Optional<String> whereMessage(Reader reader) {
        String any = Arrays.stream(ChatChannel.values()).filter(channel -> where(channel, reader.role()) != null)
                .map(channel -> "(m.channel = '" + channel.name() + "' AND " + where(channel, reader.role()) + ")").collect(Collectors.joining(" OR "));
        return any.isEmpty() ? Optional.empty() : Optional.of("(" + any + ") AND " + TicketAccess.where(reader));
    }

    void setValues(Query query, Reader reader) {
        query.setParameter("acting", reader.actingIds());
        if (TicketAccess.where(reader).contains(":myClient")) {
            query.setParameter("myClient", reader.me().clientId());
        }
    }

    public boolean isIn(Reader reader, Ticket ticket, ChatChannel channel) {
        String rule = where(channel, reader.role());
        if (rule == null || !access.canSee(reader, ticket)) {
            return false;
        }
        return em.createQuery("SELECT COUNT(t) FROM Ticket t WHERE t.id = :id AND " + rule, Long.class).setParameter("id", ticket.getId())
                .setParameter("acting", reader.actingIds()).getSingleResult() == 1;
    }

    /** The ticket itself. Someone who may not see it gets the same answer as for a wrong number. */
    Ticket ticket(Reader reader, String ticketNo) {
        return access.find(reader, ticketNo);
    }

    /** 404 and never 403, so nobody learns that the chat exists. */
    Ticket find(Reader reader, String ticketNo, ChatChannel channel) {
        return access.findIfVisible(reader, ticketNo).filter(ticket -> isIn(reader, ticket, channel)).orElseThrow(TicketAccess::notFound);
    }

    Reader reader(CurrentUser me) {
        return access.reader(me);
    }

    /** The people of a chat now, without those who are turned off. */
    List<AppUser> people(Ticket ticket, ChatChannel channel) {
        List<AppUser> all = new ArrayList<>();
        switch (channel) {
            case REPORTER_SUPERVISOR -> {
                all.add(ticket.getReporter());
                all.add(ticket.getSupervisor());
            }
            case SUPERVISOR_SOLVER -> {
                all.add(ticket.getSupervisor());
                all.add(ticket.getInternalSolver());
            }
            case CLIENT_DATASOFT -> {
                all.add(ticket.getSupervisor());
                all.add(ticket.getAnalyzer());
            }
            case ANALYZER_PM -> {
                all.add(ticket.getAnalyzer());
                all.add(ticket.getPm());
                all.add(disputes.ofTicket(ticket.getId()).map(TicketDispute::getRecheckPm).orElse(null));
            }
            case PM_DEVELOPER -> {
                all.add(ticket.getPm());
                assignments.active(ticket.getId()).stream().map(TicketAssignment::getDeveloper).forEach(all::add);
            }
        }
        Map<Long, AppUser> people = new LinkedHashMap<>();
        // An Analyzer who does not work for this client any more can still have the ticket, but cannot open it.
        all.stream().filter(user -> user != null && user.getStatus() != UserStatus.DEACTIVATED && (user.getRole() != Role.ISSUE_ANALYZER || access.canSee(user, ticket)))
                .forEach(user -> people.putIfAbsent(user.getId(), user));
        return List.copyOf(people.values());
    }

    /**
     * The name that this person may read. In a chat, people see who they talk to. Only developers never learn who else develops the
     * ticket (4.4).
     */
    static String name(AppUser user, ChatChannel channel, Reader reader) {
        boolean hidden = channel == ChatChannel.PM_DEVELOPER && reader.role() == Role.DEVELOPER && user.getRole() != Role.PROJECT_MANAGER && user.getId() != reader.me().id();
        return hidden ? "Development team" : user.getFullName();
    }
}
