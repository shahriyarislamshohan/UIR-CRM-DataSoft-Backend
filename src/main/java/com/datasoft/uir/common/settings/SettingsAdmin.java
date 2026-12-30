package com.datasoft.uir.common.settings;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.audit.AuditLogService;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Changes the time limits and other settings (UC6). */
@Service
@Transactional
public class SettingsAdmin {

    private final AppSettingRepository rows;
    private final SettingsService settings;
    private final AuditLogService audit;

    public SettingsAdmin(AppSettingRepository rows, SettingsService settings, AuditLogService audit) {
        this.rows = rows;
        this.settings = settings;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<AppSetting> all() {
        return rows.findAll(Sort.by("settingKey"));
    }

    public void change(CurrentUser me, Map<String, String> values) {
        Map<String, Object> before = new HashMap<>();
        Map<String, Object> after = new HashMap<>();
        values.forEach((key, value) -> {
            Setting setting = Arrays.stream(Setting.values()).filter(each -> each.key().equals(key)).findFirst()
                    .orElseThrow(() -> broken("This setting does not exist."));
            AppSetting row = rows.findById(key).orElseThrow();
            check(setting, row, value.strip());
            before.put(key, row.getSettingValue());
            after.put(key, value.strip());
            row.setSettingValue(value.strip());
        });
        if (settings.number(Setting.CLOSE_REMIND_WORKING_DAYS) > settings.number(Setting.CLOSE_AUTO_WORKING_DAYS)) {
            // The reminder follows, because the page has no box for it.
            AppSetting reminder = rows.findById(Setting.CLOSE_REMIND_WORKING_DAYS.key()).orElseThrow();
            before.putIfAbsent(reminder.getSettingKey(), reminder.getSettingValue());
            reminder.setSettingValue(String.valueOf(settings.number(Setting.CLOSE_AUTO_WORKING_DAYS)));
            after.put(reminder.getSettingKey(), reminder.getSettingValue());
        }
        audit.recordChange(me, null, "SETTINGS_CHANGED", "app_setting", "settings", before, after);
    }

    private static void check(Setting setting, AppSetting row, String value) {
        if (setting.isNumber()) {
            // At most 6 digits, so the number always fits.
            if (!value.matches("\\d{1,6}") || Integer.parseInt(value) < setting.min() || Integer.parseInt(value) > setting.max()) {
                throw broken(row.getDescription() + ": please write a number from " + setting.min() + " to " + setting.max() + ".");
            }
        } else if (setting == Setting.TIMEZONE) {
            if (!ZoneId.getAvailableZoneIds().contains(value)) {
                throw broken("This time zone does not exist.");
            }
        } else if (!value.equals("true") && !value.equals("false")) {
            throw broken(row.getDescription() + ": only true or false.");
        }
    }

    private static ApiException broken(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }
}
