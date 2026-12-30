package com.datasoft.uir.ticket.action;

import com.datasoft.uir.notification.NotificationLevel;
import com.datasoft.uir.notification.NotificationType;
import com.datasoft.uir.notification.Notifier;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.domain.ActorRole;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketEvent;
import com.datasoft.uir.ticket.domain.TicketNote;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.user.AppUser;
import jakarta.persistence.EntityManager;
import java.time.Instant;

/** One action on one ticket: the ticket is locked and all checks are done. Saves the change, its history and its notifications together. */
final class Step {

    private final EntityManager em;
    private final Notifier notifier;
    private final TicketAction action;
    private final String adminReason;
    private final TicketStatus from;
    final Ticket ticket;
    final Reader reader;
    /** The real person, also when they stand in for someone (4.3). */
    final AppUser actor;
    final Instant now;

    Step(EntityManager em, Notifier notifier, TicketAction action, Ticket ticket, Reader reader, AppUser actor, Instant now, String adminReason) {
        this.em = em;
        this.notifier = notifier;
        this.action = action;
        this.ticket = ticket;
        this.reader = reader;
        this.actor = actor;
        this.now = now;
        this.adminReason = adminReason;
        this.from = ticket.getStatus();
    }

    void moveTo(TicketStatus status) {
        ticket.setStatus(status);
        waitsAgain();
    }

    boolean statusChanged() {
        return ticket.getStatus() != from;
    }

    /** The client reads a line only when the status changed. The rest is work inside Datasoft. */
    Visibility changedForAll() {
        return statusChanged() ? Visibility.BOTH : Visibility.DATASOFT;
    }

    /** For the reminder about tickets that nobody checks. */
    void waitsAgain() {
        ticket.setWaitingSince(now);
        ticket.setIdleRemindedAt(null);
    }

    void history(Visibility visibility, Texts texts) {
        em.persist(new TicketEvent(ticket, action, from, ticket.getStatus(), actor, ActorRole.of(actor.getRole()), visibility, texts.everyone(),
                texts.privateDetail(adminReason), reader.isOverallAdmin(), now));
    }

    void note(Visibility visibility, String text) {
        if (text != null && !text.isBlank()) {
            TicketNote note = new TicketNote();
            note.setTicket(ticket);
            note.setVisibility(visibility);
            note.setBody(text.strip());
            note.setAuthor(actor);
            note.setCreatedAt(now);
            em.persist(note);
        }
    }

    /** This person must do something. */
    void needs(AppUser to, String title) {
        notifier.tell(to, actor.getId(), NotificationType.NEEDS_ME, NotificationLevel.IMPORTANT, ticket, title, ticket.getTitle());
    }

    /** urgent: always shown and sent again when nobody opens it (10.1). */
    void needs(AppUser to, String title, boolean urgent) {
        if (urgent) {
            notifier.tell(to, actor.getId(), NotificationType.CRITICAL_TICKET, NotificationLevel.CRITICAL, ticket, title, ticket.getTitle());
        } else {
            needs(to, title);
        }
    }

    /** Only to know. */
    void inform(AppUser to, String title) {
        notifier.tell(to, actor.getId(), NotificationType.STATUS_CHANGED, NotificationLevel.SMALL, ticket, title, ticket.getTitle());
    }

    /** For the client side. Steps of the Overall Administrator have no name there, as in the history (4.4). */
    String actorFirstName() {
        return reader.isOverallAdmin() ? "The Datasoft team" : firstName(actor);
    }

    static String firstName(AppUser user) {
        return user.getFullName().split(" ")[0];
    }
}
