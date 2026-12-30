package com.datasoft.uir.ticket.domain;

/** Why the work waits (5.3). Everyone sees the text, so there is no free text here. */
public enum HoldReason {
    WAITING_THIRD_PARTY("Waiting for another company"),
    WAITING_ACCESS("Waiting for access"),
    NEEDS_MORE_TESTING("Needs more testing"),
    WAITING_RELEASE("Waiting for the next release"),
    OTHER("Other");

    private final String text;

    HoldReason(String text) {
        this.text = text;
    }

    public String text() {
        return text;
    }
}
