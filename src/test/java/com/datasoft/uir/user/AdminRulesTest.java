package com.datasoft.uir.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.FlowTest;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/** These rules are for the whole system, so every test puts them back. */
class AdminRulesTest extends FlowTest {

    private static final String NORMAL_WEEK = week("09:00", "18:00", "18:00");

    private Browser admin;

    @BeforeEach
    void logInAdministrator() throws Exception {
        admin = logIn(person(Role.OVERALL_ADMIN, null));
    }

    @AfterEach
    void putBack() throws Exception {
        put("/admin/working-hours", NORMAL_WEEK).andExpect(status().isOk());
        put("/admin/sla-policies", "{\"policies\":[{\"priority\":\"HIGH\",\"value\":1,\"unit\":\"DAYS_WORKING\"}]}").andExpect(status().isOk());
        put("/admin/holidays", "{\"holidays\":[]}").andExpect(status().isOk());
        put("/admin/settings", """
                {"settings":[{"key":"close.auto_working_days","value":"3"},{"key":"close.remind_working_days","value":"2"},
                {"key":"session.idle_minutes","value":"30"}]}""").andExpect(status().isOk());
    }

    /** Sunday to Thursday open. Thursday can have its own end. */
    private static String week(String start, String end, String thursdayEnd) {
        StringBuilder days = new StringBuilder();
        for (String day : List.of("SUNDAY", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY")) {
            days.append("{\"day\":\"%s\",\"working\":true,\"startTime\":\"%s\",\"endTime\":\"%s\"},"
                    .formatted(day, start, day.equals("THURSDAY") ? thursdayEnd : end));
        }
        return "{\"days\":[" + days + "{\"day\":\"FRIDAY\",\"working\":false},{\"day\":\"SATURDAY\",\"working\":false}]}";
    }

    private ResultActions put(String path, String body) throws Exception {
        return admin.write(HttpMethod.PUT, path, body);
    }

    private String target(String priority) {
        return jdbc.sql("SELECT CONCAT(COALESCE(target_minutes, 'none'), ' ', clock_type) FROM sla_policy WHERE priority = ?").param(priority)
                .query(String.class).single();
    }

    // ---- rights

    private ResultActions right(Role role, String code, boolean allowed) throws Exception {
        return put("/admin/role-permissions", "{\"changes\":[{\"role\":\"%s\",\"code\":\"%s\",\"allowed\":%s}]}".formatted(role, code, allowed));
    }

    @ParameterizedTest
    @CsvSource({
            // Datasoft rights for client roles, and the other way round.
            "CLIENT_SUPERVISOR, TICKET_PLAN, true", "ROOT_USER, TICKET_DEVELOP, true", "CLIENT_ADMIN, DATASOFT_MEMBER_MANAGE, true",
            "CLIENT_ADMIN, SYSTEM_SETTINGS, true", "DEVELOPER, TICKET_REVIEW, true", "DATASOFT_ADMIN, CLIENT_MEMBER_MANAGE, true",
            // The Overall Administrator keeps everything.
            "OVERALL_ADMIN, SYSTEM_SETTINGS, false",
            // Only shown, or not even that.
            "CLIENT_ADMIN, DEVELOPER_NAMES, true", "DEVELOPER, CHAT_OTHER_COMPANY, true", "DATASOFT_ADMIN, AUDIT_VIEW, true", "DEVELOPER, NOTHING, true",
            // Only the PM and the Overall Administrator see reports by developer.
            "DATASOFT_ADMIN, REPORT_DEVELOPER, true", "DEVELOPER, REPORT_DEVELOPER, true", "PROJECT_MANAGER, TICKET_REVIEW, true"})
    void aTickBoxCannotBreakTheFixedRules(Role role, String code, boolean allowed) throws Exception {
        List<String> before = jdbc.sql("SELECT CONCAT(role, permission_code) FROM role_permission ORDER BY 1").query(String.class).list();
        right(role, code, allowed).andExpect(status().is(422));
        assertThat(jdbc.sql("SELECT CONCAT(role, permission_code) FROM role_permission ORDER BY 1").query(String.class).list()).isEqualTo(before);
    }

    @Test
    void aNewRightWorksAtOnceAndIsInTheHistory() throws Exception {
        Browser analyzer = logIn(person(Role.ISSUE_ANALYZER, null));
        analyzer.get("/teams").andExpect(status().isForbidden());
        try {
            right(Role.ISSUE_ANALYZER, "DATASOFT_MEMBER_MANAGE", true).andExpect(status().isOk());
            analyzer.get("/teams").andExpect(status().isOk());
        } finally {
            right(Role.ISSUE_ANALYZER, "DATASOFT_MEMBER_MANAGE", false).andExpect(status().isOk());
        }
        analyzer.get("/teams").andExpect(status().isForbidden());
        assertThat(jdbc.sql("SELECT action FROM audit_log WHERE entity_id = 'ISSUE_ANALYZER DATASOFT_MEMBER_MANAGE' ORDER BY id").query(String.class).list())
                .containsExactly("RIGHT_GIVEN", "RIGHT_TAKEN");
    }

    @Test
    void theGridHasTheRowsOfTheDesign() throws Exception {
        JsonNode rows = admin.read(admin.get("/admin/role-permissions").andExpect(status().isOk()));
        assertThat(rows.size()).isEqualTo(18);
        assertThat(rows.toString()).doesNotContain("AUDIT_VIEW");
        // The order of the roles is the order of the columns.
        assertThat(marks(rows.get(0))).isEqualTo("x...LLLLX");
        assertThat(marks(rows.get(2))).isEqualTo(".xx.LLLLX");
        assertThat(marks(rows.get(8))).isEqualTo("...x...xX");
        assertThat(marks(rows.get(16))).isEqualTo("LLLLLXXLX");
        assertThat(marks(rows.get(17))).isEqualTo("LXLLXLLLX");
    }

    /** x can be changed and is on, "." can be changed and is off, X and L are locked. */
    private static String marks(JsonNode row) {
        StringBuilder text = new StringBuilder();
        row.path("roles").forEach(cell -> text.append(cell.path("locked").asBoolean()
                ? (cell.path("allowed").asBoolean() ? 'X' : 'L') : (cell.path("allowed").asBoolean() ? 'x' : '.')));
        return text.toString();
    }

    // ---- deadlines

    @ParameterizedTest
    @CsvSource({"2, HOURS_CALENDAR, 120 CALENDAR", "4, HOURS_WORKING, 240 WORKING", "1, DAYS_WORKING, 540 WORKING", "3, DAYS_WORKING, 1620 WORKING"})
    void theUnitGivesTheRightTarget(int value, String unit, String expected) throws Exception {
        put("/admin/sla-policies", "{\"policies\":[{\"priority\":\"HIGH\",\"value\":%d,\"unit\":\"%s\"}]}".formatted(value, unit)).andExpect(status().isOk())
                .andExpect(jsonPath("$[1].priority").value("HIGH")).andExpect(jsonPath("$[1].value").value(value)).andExpect(jsonPath("$[1].unit").value(unit));
        assertThat(target("HIGH")).isEqualTo(expected);
    }

    @Test
    void newWorkingHoursChangeOnlyTheTargetsInDays() throws Exception {
        put("/admin/working-hours", week("09:00", "18:00", "15:00")).andExpect(status().isOk()).andExpect(jsonPath("$[0].day").value("SUNDAY"));
        // The shortest open day has 6 hours.
        assertThat(target("HIGH")).isEqualTo("360 WORKING");
        assertThat(target("NORMAL")).isEqualTo("1080 WORKING");
        assertThat(target("CRITICAL")).isEqualTo("120 CALENDAR");
        assertThat(target("LOW")).startsWith("none");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"priority\":\"HIGH\",\"value\":0,\"unit\":\"HOURS_WORKING\"}", "{\"priority\":\"HIGH\",\"value\":null,\"unit\":\"HOURS_WORKING\"}",
            "{\"priority\":\"HIGH\",\"value\":5,\"unit\":null}", "{\"priority\":\"HIGH\",\"value\":100000,\"unit\":\"DAYS_WORKING\"}",
            "{\"priority\":\"LOW\",\"value\":5,\"unit\":\"DAYS_WORKING\"}"})
    void aWrongDeadlineIsRefused(String policy) throws Exception {
        put("/admin/sla-policies", "{\"policies\":[" + policy + "]}").andExpect(status().is4xxClientError());
        assertThat(target("HIGH")).isEqualTo("540 WORKING");
        assertThat(target("LOW")).startsWith("none");
    }

    @Test
    void timesAndWorkingHoursAreSavedTogetherOrNotAtAll() throws Exception {
        String days = week("09:00", "15:00", "15:00").replace("{\"days\":", "").replaceFirst("}$", "");
        String body = "{\"policies\":[{\"priority\":\"HIGH\",\"value\":%d,\"unit\":\"DAYS_WORKING\"}],\"days\":" + days + "}";
        put("/admin/sla-policies", body.formatted(100_000)).andExpect(status().is(422));
        admin.get("/admin/working-hours").andExpect(jsonPath("$[0].endTime").value("18:00:00"));
        put("/admin/sla-policies", body.formatted(2)).andExpect(status().isOk());
        assertThat(target("HIGH")).isEqualTo("720 WORKING");
    }

    @Test
    void aWeekWithoutAnOpenDayOrWithAWrongTimeIsRefused() throws Exception {
        put("/admin/working-hours", NORMAL_WEEK.replace("true", "false")).andExpect(status().is(422));
        put("/admin/working-hours", week("18:00", "09:00", "09:00")).andExpect(status().is(422));
        put("/admin/working-hours", NORMAL_WEEK.replace("SATURDAY", "FRIDAY")).andExpect(status().is(422));
        assertThat(target("HIGH")).isEqualTo("540 WORKING");
    }

    // ---- holidays and settings

    @Test
    void holidaysAreAddedAndRemoved() throws Exception {
        put("/admin/holidays", "{\"holidays\":[{\"date\":\"2027-03-26\",\"name\":\"Independence Day\"},{\"date\":\"2027-02-21\",\"name\":\"Mother Language Day\"}]}")
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].date").value("2027-02-21")).andExpect(jsonPath("$.length()").value(2));
        put("/admin/holidays", "{\"holidays\":[{\"date\":\"2027-03-26\",\"name\":\"Independence Day\"}]}").andExpect(jsonPath("$.length()").value(1));
        admin.get("/admin/holidays").andExpect(jsonPath("$[0].name").value("Independence Day"));
        put("/admin/holidays", "{\"holidays\":[{\"date\":\"2027-03-26\",\"name\":\"A\"},{\"date\":\"2027-03-26\",\"name\":\"B\"}]}").andExpect(status().is(422));
    }

    @Test
    void aSettingWorksForTheNextLogin() throws Exception {
        put("/admin/settings", "{\"settings\":[{\"key\":\"session.idle_minutes\",\"value\":\"45\"}]}").andExpect(status().isOk());
        logIn(person(Role.DEVELOPER, null)).get("/auth/me").andExpect(jsonPath("$.idleMinutes").value(45));
        // The reminder can never be after the closing.
        put("/admin/settings", "{\"settings\":[{\"key\":\"close.auto_working_days\",\"value\":\"1\"}]}").andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.key == 'close.remind_working_days')].value").value("1"));
        assertThat(jdbc.sql("SELECT detail FROM audit_log WHERE action = 'SETTINGS_CHANGED' ORDER BY id DESC LIMIT 1").query(String.class).single())
                .contains("close.remind_working_days");
    }

    @ParameterizedTest
    @CsvSource({"session.idle_minutes, 0", "session.idle_minutes, -5", "session.idle_minutes, many", "login.max_failures, 11", "upload.max_mb, 21",
            "notify.sms_enabled, maybe", "business.timezone, Moon/Base", "no.such.setting, 1", "session.idle_minutes, 99999999999"})
    void aWrongSettingIsRefused(String key, String value) throws Exception {
        put("/admin/settings", "{\"settings\":[{\"key\":\"%s\",\"value\":\"%s\"}]}".formatted(key, value)).andExpect(status().is(422));
    }
}
