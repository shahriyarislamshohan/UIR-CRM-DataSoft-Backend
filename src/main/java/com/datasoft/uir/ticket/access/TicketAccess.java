package com.datasoft.uir.ticket.access;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketRepository;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Backups;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who can see a ticket (4.3). There is only one rule, in where(): lists and single tickets use the same text, so they can
 * never be different.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class TicketAccess {

    private final TicketRepository tickets;
    private final Backups backups;
    private final EntityManager em;

    public TicketAccess(TicketRepository tickets, Backups backups, EntityManager em) {
        this.tickets = tickets;
        this.backups = backups;
        this.em = em;
    }

    public Reader reader(CurrentUser me) {
        return new Reader(me, backups.actingIds(me.id()));
    }

    /** A condition for the ticket "t". Set its values with setValues. */
    public static String where(Reader reader) {
        // The company comes first for every client role, so a mistake in the second part can never open another company.
        String company = "t.client.id = :myClient AND ";
        String known = "t.sentToDatasoftAt IS NOT NULL AND ";
        return switch (reader.role()) {
            case ROOT_USER -> company + "t.reporter.id IN :acting";
            case CLIENT_SUPERVISOR -> company + "(t.supervisor.id IN :acting OR t.internalSolver.id IN :acting)";
            case INTERNAL_SOLVER -> company + "t.internalSolver.id IN :acting";
            case CLIENT_ADMIN -> company + "1 = 1";
            case ISSUE_ANALYZER -> known + "EXISTS (SELECT 1 FROM ClientAnalyzer a WHERE a.id.clientId = t.client.id AND a.id.analyzerId IN :acting)";
            case PROJECT_MANAGER -> known + "(t.pm.id IN :acting OR EXISTS (SELECT 1 FROM TicketDispute d WHERE d.ticket.id = t.id AND d.recheckPm.id IN :acting))";
            case DEVELOPER -> known + "EXISTS (SELECT 1 FROM TicketAssignment w WHERE w.ticket.id = t.id AND w.developer.id IN :acting AND w.endedAt IS NULL)";
            case DATASOFT_ADMIN -> known + "1 = 1";
            case OVERALL_ADMIN -> "1 = 1";
        };
    }

    public static void setValues(Query query, Reader reader) {
        String where = where(reader);
        if (where.contains(":acting")) {
            query.setParameter("acting", reader.actingIds());
        }
        if (where.contains(":myClient")) {
            query.setParameter("myClient", reader.me().clientId());
        }
    }

    public boolean canSee(Reader reader, Ticket ticket) {
        Query query = em.createQuery("SELECT COUNT(t) FROM Ticket t WHERE t.id = :id AND " + where(reader), Long.class).setParameter("id", ticket.getId());
        setValues(query, reader);
        return (long) query.getSingleResult() == 1;
    }

    /** For the jobs, where nobody is logged in. */
    public boolean canSee(AppUser user, Ticket ticket) {
        CurrentUser as = new CurrentUser(user.getId(), user.getRole(), user.getClient() == null ? null : user.getClient().getId(), List.of(), "");
        return canSee(reader(as), ticket);
    }

    /** 404 and never 403, so nobody learns that the ticket exists. */
    public Ticket find(Reader reader, String ticketNo) {
        return findIfVisible(reader, ticketNo).orElseThrow(TicketAccess::notFound);
    }

    public Optional<Ticket> findIfVisible(Reader reader, String ticketNo) {
        return tickets.findByTicketNo(ticketNo).filter(ticket -> canSee(reader, ticket));
    }

    public static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "Ticket not found. Please check the number.");
    }
}
