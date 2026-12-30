package com.datasoft.uir.common.settings;

/** The keys of app_setting (V4), and the values that the Overall Administrator may write. */
public enum Setting {

    TIMEZONE("business.timezone"),
    SESSION_IDLE_MINUTES("session.idle_minutes", 5, 480),
    // The limiter stops at 10 tries, so a higher number would never lock an account.
    LOGIN_MAX_FAILURES("login.max_failures", 1, 10),
    LOGIN_LOCK_MINUTES("login.lock_minutes", 1, 1440),
    LOGIN_CODE_MINUTES("login.code_minutes", 1, 60),
    INVITE_HOURS("token.invite_hours", 1, 720),
    RESET_MINUTES("token.reset_minutes", 5, 1440),
    REVIEW_REMIND_MINUTES("review.remind_minutes", 1, 10_000),
    CLOSE_AUTO_WORKING_DAYS("close.auto_working_days", 1, 60),
    CLOSE_REMIND_WORKING_DAYS("close.remind_working_days", 1, 60),
    REOPEN_WINDOW_DAYS("reopen.window_days", 1, 365),
    REOPEN_ALERT_AFTER("reopen.alert_after", 1, 100),
    NO_NEW_DATE_MINUTES("deadline.no_new_date_minutes", 1, 10_000),
    CHAT_EDIT_MINUTES("chat.edit_minutes", 1, 1440),
    NOTIFY_RESEND_MINUTES("notify.resend_minutes", 1, 1440),
    NOTIFY_BACKUP_MINUTES("notify.backup_minutes", 1, 1440),
    SMS_ENABLED("notify.sms_enabled"),
    // The server takes no file above 20 MB (spring.servlet.multipart).
    UPLOAD_MAX_MB("upload.max_mb", 1, 20);

    private final String key;
    private final int min;
    private final int max;

    /** Not a number. */
    Setting(String key) {
        this(key, 0, 0);
    }

    Setting(String key, int min, int max) {
        this.key = key;
        this.min = min;
        this.max = max;
    }

    public String key() {
        return key;
    }

    boolean isNumber() {
        return max > 0;
    }

    int min() {
        return min;
    }

    int max() {
        return max;
    }
}
