package com.datasoft.uir.ticket.action;

import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.domain.TicketEvent;
import com.datasoft.uir.user.Role;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The texts of one line in the history. Each side reads its own text, so a private note never gets into the text of the others.
 *
 * @param everyone what everybody may read who can see the line, also a Root User
 * @param client   for the client side, except the Root User
 * @param datasoft for Datasoft, without names of developers
 * @param pm       for the PM team leader and the Overall Administrator, with names of developers
 */
public record Texts(String everyone, String client, String datasoft, String pm) {

    private static final String REASON = "adminReason";

    public static Texts all(String text) {
        return new Texts(text, null, null, null);
    }

    /** The Root User sees only that something happened. */
    public static Texts inside(String everyone, String client) {
        return new Texts(everyone, client, null, null);
    }

    public Map<String, Object> privateDetail(String adminReason) {
        Map<String, Object> detail = new LinkedHashMap<>();
        put(detail, "client", client);
        put(detail, "datasoft", datasoft);
        put(detail, "pm", pm);
        put(detail, REASON, adminReason);
        return detail.isEmpty() ? null : detail;
    }

    private static void put(Map<String, Object> detail, String key, String text) {
        if (text != null) {
            detail.put(key, text);
        }
    }

    /** The best text that this person may read. */
    public static String read(TicketEvent event, Reader reader) {
        Map<String, Object> detail = event.getPrivateDetail() == null ? Map.of() : event.getPrivateDetail();
        String text = switch (reader.role()) {
            case ROOT_USER -> event.getPublicMessage();
            case CLIENT_SUPERVISOR, INTERNAL_SOLVER, CLIENT_ADMIN -> first(detail, event, "client");
            case ISSUE_ANALYZER, DATASOFT_ADMIN, DEVELOPER -> first(detail, event, "datasoft");
            case PROJECT_MANAGER -> reader.seesDevelopersOf(event.getTicket()) ? first(detail, event, "pm", "datasoft") : first(detail, event, "datasoft");
            case OVERALL_ADMIN -> first(detail, event, "pm", "datasoft", "client");
        };
        return reader.role() == Role.OVERALL_ADMIN && detail.get(REASON) != null ? text + ". Reason of the administrator: " + detail.get(REASON) : text;
    }

    private static String first(Map<String, Object> detail, TicketEvent event, String... keys) {
        for (String key : keys) {
            if (detail.get(key) != null) {
                return (String) detail.get(key);
            }
        }
        return event.getPublicMessage();
    }
}
