package com.datasoft.uir.notification;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.notification.NotificationController.PreferenceChange;
import com.datasoft.uir.notification.NotificationController.PreferenceView;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** How each person wants to be told (UC22). */
@Service
@Transactional
public class Preferences {

    private final NotificationPreferenceRepository rows;
    private final SettingsService settings;

    public Preferences(NotificationPreferenceRepository rows, SettingsService settings) {
        this.rows = rows;
        this.settings = settings;
    }

    boolean inApp(long userId, NotificationType type, NotificationLevel level) {
        return level != NotificationLevel.SMALL || type.inAppLocked() || find(userId, type).map(NotificationPreference::isInApp).orElse(true);
    }

    boolean email(long userId, NotificationType type, NotificationLevel level) {
        return level == NotificationLevel.CRITICAL
                || (level == NotificationLevel.IMPORTANT && (type.emailLocked() || find(userId, type).map(NotificationPreference::isEmail).orElse(true)));
    }

    boolean sms(NotificationType type, NotificationLevel level) {
        return level == NotificationLevel.CRITICAL && type.isUrgent() && settings.isOn(Setting.SMS_ENABLED);
    }

    private Optional<NotificationPreference> find(long userId, NotificationType type) {
        return rows.findById(new NotificationPreference.Id(userId, type.name()));
    }

    @Transactional(readOnly = true)
    public List<PreferenceView> of(CurrentUser me) {
        return Arrays.stream(NotificationType.values()).map(type -> view(me, type)).toList();
    }

    private PreferenceView view(CurrentUser me, NotificationType type) {
        NotificationPreference own = find(me.id(), type).orElse(null);
        return new PreferenceView(type, type.label(), type.inAppLocked() || own == null || own.isInApp(),
                type.emailLocked() ? type.emailAtFirst() : own == null || own.isEmail(), type.inAppLocked(), type.emailLocked(),
                type.isUrgent() && settings.isOn(Setting.SMS_ENABLED));
    }

    public List<PreferenceView> change(CurrentUser me, List<PreferenceChange> changes) {
        for (PreferenceChange change : changes) {
            NotificationType type = change.group();
            if ((type.inAppLocked() && !change.inApp()) || (type.emailLocked() && change.email() != type.emailAtFirst())) {
                throw new ApiException(ErrorCode.RULE_BROKEN, "This cannot be changed: " + type.label() + ".");
            }
            NotificationPreference row = find(me.id(), type).orElseGet(NotificationPreference::new);
            row.setId(new NotificationPreference.Id(me.id(), type.name()));
            row.setInApp(change.inApp());
            row.setEmail(change.email());
            rows.save(row);
        }
        rows.flush();
        return of(me);
    }
}
