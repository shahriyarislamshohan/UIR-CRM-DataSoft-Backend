package com.datasoft.uir.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.datasoft.uir.IntegrationTest;
import com.datasoft.uir.common.audit.AuditEntry;
import com.datasoft.uir.common.audit.AuditLog;
import com.datasoft.uir.common.audit.AuditLogService;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.user.Role;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Transactional;

import static org.mockito.Mockito.when;

class SettingsAndAuditTest extends IntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-30T04:15:00Z");

    @MockitoBean
    Clock clock;

    @Autowired
    SettingsService settings;

    @Autowired
    AuditLogService audit;

    @Autowired
    EntityManager em;

    @Autowired
    JdbcClient jdbc;

    @Test
    void theKeysAreTheSameAsInTheDatabase() {
        assertThat(jdbc.sql("SELECT setting_key FROM app_setting").query(String.class).list())
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(Setting.values()).map(Setting::key).toList());
    }

    @Test
    void readsTheDefaultValues() {
        assertThat(settings.number(Setting.LOGIN_MAX_FAILURES)).isEqualTo(5);
        assertThat(settings.isOn(Setting.SMS_ENABLED)).isFalse();
        assertThat(settings.zone()).isEqualTo(ZoneId.of("Asia/Dhaka"));
        assertThatThrownBy(() -> settings.isOn(Setting.UPLOAD_MAX_MB)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @Transactional
    void aChangeWorksAtOnce() {
        jdbc.sql("UPDATE app_setting SET setting_value = '7' WHERE setting_key = 'login.max_failures'").update();

        assertThat(settings.number(Setting.LOGIN_MAX_FAILURES)).isEqualTo(7);
    }

    @Test
    @Transactional
    void savesWhoDidWhatAndWhen() {
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);

        audit.record(new AuditEntry(1L, Role.OVERALL_ADMIN, 2L, "SETTING_CHANGED", "app_setting", "upload.max_mb",
                Map.of("old", "20", "new", "30"), "10.0.0.1"));
        em.flush();
        em.clear();

        AuditLog row = em.createQuery("from AuditLog where action = 'SETTING_CHANGED'", AuditLog.class).getSingleResult();
        assertThat(row.getActorRole()).isEqualTo(Role.OVERALL_ADMIN);
        assertThat(row.getDetail()).containsEntry("old", "20").containsEntry("new", "30");
        assertThat(row.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void refusesToSaveOutsideTheTransactionOfTheChange() {
        AuditEntry entry = new AuditEntry(null, null, null, "TEST", "TEST", null, null, null);

        assertThatThrownBy(() -> audit.record(entry)).isInstanceOf(IllegalTransactionStateException.class);
    }
}
