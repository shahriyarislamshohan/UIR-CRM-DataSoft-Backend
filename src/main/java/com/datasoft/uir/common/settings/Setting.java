package com.datasoft.uir.common.settings;

/** The keys of app_setting (V4). */
public enum Setting {
    TIMEZONE("business.timezone"),
    SESSION_IDLE_MINUTES("session.idle_minutes"),
    LOGIN_MAX_FAILURES("login.max_failures"),
    LOGIN_LOCK_MINUTES("login.lock_minutes"),
    LOGIN_CODE_MINUTES("login.code_minutes"),
    INVITE_HOURS("token.invite_hours"),
    RESET_MINUTES("token.reset_minutes"),
    REVIEW_REMIND_MINUTES("review.remind_minutes"),
    CLOSE_AUTO_WORKING_DAYS("close.auto_working_days"),
    CLOSE_REMIND_WORKING_DAYS("close.remind_working_days"),
    REOPEN_WINDOW_DAYS("reopen.window_days"),
    REOPEN_ALERT_AFTER("reopen.alert_after"),
    NO_NEW_DATE_MINUTES("deadline.no_new_date_minutes"),
    CHAT_EDIT_MINUTES("chat.edit_minutes"),
    NOTIFY_RESEND_MINUTES("notify.resend_minutes"),
    NOTIFY_BACKUP_MINUTES("notify.backup_minutes"),
    SMS_ENABLED("notify.sms_enabled"),
    UPLOAD_MAX_MB("upload.max_mb");

    private final String key;

    Setting(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }
}
