package com.datasoft.uir.live;

import java.util.Collection;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Tells open pages that something is new (10.4). Only what it is about, never its content: the page loads it through the API, where the
 * rights are checked. It is sent after the commit, so a change that fails tells nobody.
 */
@Component
public class Live {

    public enum Kind {
        TICKET_CHANGED,
        CHAT_MESSAGE,
        NOTIFICATION
    }

    /** What the browser gets. channel only for a chat message. */
    public record Event(Kind type, String ticketNo, String channel) {
    }

    /** For everyone who can see the ticket. */
    record TicketChanged(String ticketNo) {
    }

    record ForUsers(List<Long> userIds, Event event) {
    }

    private final ApplicationEventPublisher events;

    public Live(ApplicationEventPublisher events) {
        this.events = events;
    }

    public void ticketChanged(String ticketNo) {
        events.publishEvent(new TicketChanged(ticketNo));
    }

    public void chat(Collection<Long> userIds, String ticketNo, String channel) {
        events.publishEvent(new ForUsers(List.copyOf(userIds), new Event(Kind.CHAT_MESSAGE, ticketNo, channel)));
    }

    public void notification(long userId) {
        events.publishEvent(new ForUsers(List.of(userId), new Event(Kind.NOTIFICATION, null, null)));
    }
}
