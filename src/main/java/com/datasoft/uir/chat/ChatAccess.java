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
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    /** What a developer reads in place of the name of another developer (4.4). */
    static final String HIDDEN = "Development team";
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

    /** What the chats of some tickets need, loaded at once. */
    record Known(Map<Long, List<AppUser>> developers, Map<Long, AppUser> askedPms, Set<List<Long>> analyzersOfClients) {
    }

    Known known(Collection<Ticket> tickets) {
        List<Long> ids = tickets.stream().map(Ticket::getId).distinct().toList();
        if (ids.isEmpty()) {
            return new Known(Map.of(), Map.of(), Set.of());
        }
        Map<Long, List<AppUser>> developers = assignments.activeOf(ids).stream()
                .collect(Collectors.groupingBy(work -> work.getTicket().getId(), Collectors.mapping(TicketAssignment::getDeveloper, Collectors.toList())));
        Map<Long, AppUser> asked = disputes.ofTickets(ids).stream().filter(row -> row.getRecheckPm() != null).collect(Collectors.toMap(row -> row.getTicket().getId(), TicketDispute::getRecheckPm));
        Set<List<Long>> links = em.createQuery("SELECT a.id.clientId, a.id.analyzerId FROM ClientAnalyzer a WHERE a.id.clientId IN :clients", Object[].class)
                .setParameter("clients", tickets.stream().map(ticket -> ticket.getClient().getId()).distinct().toList()).getResultList().stream()
                .map(row -> List.of((Long) row[0], (Long) row[1])).collect(Collectors.toSet());
        return new Known(developers, asked, links);
    }

    List<AppUser> people(Ticket ticket, ChatChannel channel) {
        return people(ticket, channel, known(List.of(ticket)));
    }

    /** The people of a chat now, without those who are turned off. */
    List<AppUser> people(Ticket ticket, ChatChannel channel, Known known) {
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
                all.add(known.askedPms().get(ticket.getId()));
            }
            case PM_DEVELOPER -> {
                all.add(ticket.getPm());
                all.addAll(known.developers().getOrDefault(ticket.getId(), List.of()));
            }
        }
        Map<Long, AppUser> people = new LinkedHashMap<>();
        // An Analyzer who does not work for this client any more can still have the ticket, but cannot open it.
        all.stream().filter(user -> user != null && user.getStatus() != UserStatus.DEACTIVATED && (user.getRole() != Role.ISSUE_ANALYZER || known.analyzersOfClients().contains(List.of(ticket.getClient().getId(), user.getId()))))
                .forEach(user -> people.putIfAbsent(user.getId(), user));
        return List.copyOf(people.values());
    }

    /**
     * The name that this person may read. In a chat, people see who they talk to. Only developers never learn who else develops the
     * ticket (4.4).
     */
    static String name(AppUser user, ChatChannel channel, Reader reader) {
        boolean hidden = channel == ChatChannel.PM_DEVELOPER && reader.role() == Role.DEVELOPER && user.getRole() != Role.PROJECT_MANAGER && user.getId() != reader.me().id();
        return hidden ? HIDDEN : user.getFullName();
    }
}
