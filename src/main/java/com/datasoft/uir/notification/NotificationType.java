package com.datasoft.uir.notification;

/** The six groups of the settings page (10.3). The level of a message decides what is possible: small ones go by no email, and the others are always shown (10.1). */
public enum NotificationType {
    CRITICAL_TICKET("Critical ticket", true, true),
    DEADLINE_MISSED("Deadline is missed", true, true),
    NEEDS_ME("A ticket needs me", true, false),
    DEADLINE_NEAR("Deadline is near", true, false),
    STATUS_CHANGED("Status changed", false, true),
    CHAT_MESSAGE("New chat message", false, true);

    private final String label;
    private final boolean inAppLocked;
    private final boolean emailLocked;

    NotificationType(String label, boolean inAppLocked, boolean emailLocked) {
        this.label = label;
        this.inAppLocked = inAppLocked;
        this.emailLocked = emailLocked;
    }

    public String label() {
        return label;
    }

    boolean inAppLocked() {
        return inAppLocked;
    }

    boolean emailLocked() {
        return emailLocked;
    }

    /** Critical ones cannot be turned off, and may go by SMS. */
    boolean isUrgent() {
        return this == CRITICAL_TICKET || this == DEADLINE_MISSED;
    }

    /** Without an own choice: everything that goes by email at all. */
    boolean emailAtFirst() {
        return this != STATUS_CHANGED && this != CHAT_MESSAGE;
    }
}
