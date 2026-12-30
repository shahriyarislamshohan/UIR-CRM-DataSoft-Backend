package com.datasoft.uir.common.settings;

import java.time.ZoneId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the values that the Overall Administrator can change. Always from the database, so a change works at once. */
@Service
@Transactional(readOnly = true)
public class SettingsService {

    private final AppSettingRepository settings;

    public SettingsService(AppSettingRepository settings) {
        this.settings = settings;
    }

    public int number(Setting setting) {
        return Integer.parseInt(text(setting));
    }

    public boolean isOn(Setting setting) {
        return switch (text(setting)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalStateException("The setting " + setting.key() + " must be true or false");
        };
    }

    public ZoneId zone() {
        return ZoneId.of(text(Setting.TIMEZONE));
    }

    private String text(Setting setting) {
        return settings.findById(setting.key())
                .orElseThrow(() -> new IllegalStateException("The setting " + setting.key() + " is missing"))
                .getSettingValue();
    }
}
