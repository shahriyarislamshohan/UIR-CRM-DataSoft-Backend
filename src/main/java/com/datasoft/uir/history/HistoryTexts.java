package com.datasoft.uir.history;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Makes a sentence from a saved change. A new kind of change still gives a readable text. */
final class HistoryTexts {

    /** Changes of an account that belong to logging in. */
    static final List<String> LOGINS = List.of("ACCOUNT_LOCKED", "ACCOUNT_ACTIVATED", "PASSWORD_CHANGED");

    private HistoryTexts() {
    }

    /** The Overall Administrator reads the most exact text, as in the ticket itself. */
    static String ofTicket(String everyone, Map<String, Object> detail) {
        String text = everyone;
        for (String reader : List.of("client", "datasoft", "pm")) {
            text = detail.get(reader) instanceof String own ? own : text;
        }
        return detail.get("adminReason") instanceof String reason ? text + ". Reason of the administrator: " + reason : text;
    }

    static String ofChange(String action, String name, Map<String, Object> detail) {
        String who = name != null ? name : detail.get("name") instanceof String saved ? saved : "someone";
        return switch (action) {
            case "ACCOUNT_LOCKED" -> "Locked the account of " + who + " after too many wrong passwords";
            case "ACCOUNT_ACTIVATED" -> "Set the first password";
            case "PASSWORD_CHANGED" -> "Set a new password";
            case "USER_INVITED" -> "Invited " + who;
            case "INVITE_SENT_AGAIN" -> "Sent the invitation of " + who + " again";
            case "USER_TURNED_OFF" -> "Turned off the account of " + who;
            case "USER_TURNED_ON" -> "Turned on the account of " + who;
            case "USER_CHANGED" -> "Changed the account of " + who + changes(detail);
            case "RIGHT_GIVEN" -> "Gave the right “" + detail.get("right") + "” to " + detail.get("role");
            case "RIGHT_TAKEN" -> "Took the right “" + detail.get("right") + "” from " + detail.get("role");
            case "CLIENT_ADDED" -> "Added the client " + who;
            case "CLIENT_CHANGED" -> "Changed the client " + who + changes(detail);
            case "CLIENT_LOGO_CHANGED" -> "Changed the logo of " + who;
            case "CLIENT_PRODUCT_ADDED" -> "Added the product " + detail.get("name") + " to a client";
            case "PRODUCT_ADDED" -> "Added the product " + detail.get("name");
            case "ANALYZERS_CHANGED" -> "Changed the Analyzers of " + who + changes(detail);
            case "TEAM_ADDED" -> "Made the team " + who;
            case "TEAM_CHANGED" -> "Changed the team " + who + changes(detail);
            case "DEADLINES_CHANGED" -> "Changed the deadlines" + changes(detail);
            case "WORKING_HOURS_CHANGED" -> "Changed the working hours" + changes(detail);
            case "HOLIDAYS_CHANGED" -> "Changed the holidays" + changes(detail);
            case "SETTINGS_CHANGED" -> "Changed the settings" + changes(detail);
            default -> action.charAt(0) + action.substring(1).toLowerCase(java.util.Locale.ROOT).replace('_', ' ') + (name == null ? "" : ": " + name);
        };
    }

    /** For example ": phone from 017 to 018". */
    private static String changes(Map<String, Object> detail) {
        String text = detail.entrySet().stream().filter(one -> one.getValue() instanceof Map<?, ?> change && change.containsKey("new")).map(one -> {
            Map<?, ?> change = (Map<?, ?>) one.getValue();
            Object old = change.get("old");
            Object fresh = change.get("new");
            if (old == null) {
                return one.getKey() + ": " + fresh;
            }
            return fresh == null ? one.getKey() + " removed" : one.getKey() + " from " + old + " to " + fresh;
        }).collect(Collectors.joining(", "));
        return text.isEmpty() ? "" : ": " + text;
    }
}
