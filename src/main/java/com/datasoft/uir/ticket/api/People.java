package com.datasoft.uir.ticket.api;

import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.domain.ActorRole;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.user.AppUser;

/** Which names a person may read (4.4). */
final class People {

    static final String DATASOFT = "Datasoft team";
    static final String DEVELOPERS = "Development team";

    private People() {
    }

    /** The name next to a step in the history. */
    static String actor(AppUser actor, ActorRole role, Ticket ticket, Reader reader) {
        if (role == ActorRole.SYSTEM || actor == null) {
            return "UIR";
        }
        boolean stepOfClient = role == ActorRole.ROOT_USER || role == ActorRole.CLIENT_SUPERVISOR || role == ActorRole.INTERNAL_SOLVER
                || role == ActorRole.CLIENT_ADMIN;
        if (stepOfClient || reader.isOverallAdmin()) {
            return actor.getFullName();
        }
        if (reader.ofClient()) {
            return DATASOFT;
        }
        boolean hidden = role == ActorRole.DEVELOPER && !reader.seesDevelopersOf(ticket) && !actor.getId().equals(reader.me().id());
        return hidden ? DEVELOPERS : actor.getFullName();
    }

    /** Who has the ticket now. reporterIsAsked: the supervisor waits for an answer. adminsDecide: a dispute waits for both administrators. */
    static String withNow(Ticket ticket, boolean reporterIsAsked, boolean adminsDecide, Reader reader) {
        if (adminsDecide && ticket.getStatus() == TicketStatus.RETURNED) {
            return "Both administrators";
        }
        return switch (ticket.getStatus()) {
            case CLOSED -> "Nobody";
            case NEW, IN_REVIEW, WITH_INTERNAL_SOLVER, RETURNED, WAITING_FOR_CLIENT -> client(ticket, reporterIsAsked, reader);
            case ON_HOLD -> ticket.getRoute() == TicketRoute.INTERNAL ? client(ticket, false, reader) : datasoft(ticket, reader);
            case SOLVED -> seesClient(reader)
                    ? person(ticket.getReporterFeedback() == null ? ticket.getReporter() : ticket.getSupervisor()) : ticket.getClient().getName();
            case WITH_DATASOFT, PLANNED, IN_PROGRESS -> datasoft(ticket, reader);
        };
    }

    private static boolean seesClient(Reader reader) {
        return reader.ofClient() || reader.isOverallAdmin();
    }

    /** Datasoft sees only the company, because the inside steps are private. */
    private static String client(Ticket ticket, boolean reporterIsAsked, Reader reader) {
        if (!seesClient(reader)) {
            return ticket.getClient().getName();
        }
        return switch (ticket.getStatus()) {
            case WITH_INTERNAL_SOLVER, ON_HOLD -> person(ticket.getInternalSolver());
            case IN_REVIEW -> person(reporterIsAsked ? ticket.getReporter() : ticket.getSupervisor());
            default -> person(ticket.getSupervisor());
        };
    }

    private static String datasoft(Ticket ticket, Reader reader) {
        if (reader.ofClient()) {
            return DATASOFT;
        }
        if (ticket.getRoute() == TicketRoute.DATASOFT_GENERAL) {
            return person(ticket.getGeneralAdmin());
        }
        return switch (ticket.getStatus()) {
            case WITH_DATASOFT -> person(ticket.getPm() == null ? ticket.getAnalyzer() : ticket.getPm());
            default -> ticket.isPmCheckPending() ? person(ticket.getPm()) : DEVELOPERS;
        };
    }

    private static String person(AppUser user) {
        return user == null ? "Nobody" : user.getFullName() + ", " + user.getRole().label();
    }
}
