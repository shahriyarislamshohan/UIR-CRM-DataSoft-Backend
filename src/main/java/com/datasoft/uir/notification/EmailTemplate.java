package com.datasoft.uir.notification;

/** The text of each email is in resources/templates/email. */
public enum EmailTemplate {
    LOGIN_CODE("Your UIR login code"),
    INVITE("Welcome to UIR: set your password"),
    PASSWORD_RESET("Set a new password for UIR"),
    ACCOUNT_LOCKED("Your UIR account is locked"),
    /** The subject is the title of the notification. */
    NOTIFICATION(null);

    private final String subject;

    EmailTemplate(String subject) {
        this.subject = subject;
    }

    public String subject() {
        return subject;
    }

    String file() {
        return "email/" + name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
    }
}
