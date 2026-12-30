package com.datasoft.uir.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.ticket.TicketFlow;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** UC25 with numbers that are counted by hand. The times in the database are UTC, six hours before Dhaka. */
class ReportTest extends TicketFlow {

    private static final String DECEMBER = "?from=2026-12-01&to=2026-12-31";
    private int number;

    @BeforeEach
    void company() {
        newCompany();
        linkDatasoft();
    }

    /** submitted and solved in December, as text or null. */
    private long ticket(String route, String submitted, String solved) {
        String ticketNo = "REP-" + client.getId() + "-" + ++number;
        boolean datasoft = !route.equals("INTERNAL");
        jdbc.sql("""
                INSERT INTO ticket (ticket_no, client_id, client_product_id, title, description, reported_urgency, status, route, reporter_id, supervisor_id, analyzer_id, team_id, pm_id,
                                    submitted_at, sent_to_datasoft_at, solved_at, waiting_since)
                VALUES (?, ?, ?, 'T', 'D', 'HIGH', IF(? IS NULL, 'IN_REVIEW', 'SOLVED'), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(ticketNo, client.getId(), product.getId(), solved, route, reporter.getId(), supervisor.getId(), datasoft ? analyzer.getId() : null, datasoft ? team : null,
                        datasoft ? pm.getId() : null, submitted, datasoft ? submitted : null, solved, submitted).update();
        return jdbc.sql("SELECT id FROM ticket WHERE ticket_no = ?").param(ticketNo).query(Long.class).single();
    }

    private void deadline(long ticket, int cycle, String priority, String started, String ended, String state) {
        jdbc.sql("""
                INSERT INTO ticket_deadline (ticket_id, cycle_no, priority, clock_type, started_at, remind_50_at, remind_75_at, due_at, state, created_by, ended_at)
                VALUES (?, ?, ?, 'WORKING', ?, ?, ?, ?, ?, ?, ?)""").params(ticket, cycle, priority, started, started, started, started, state, supervisor.getId(), ended).update();
    }

    private void stars(long ticket, int stars) {
        jdbc.sql("INSERT INTO ticket_rating (ticket_id, stars, rated_by, rated_at) VALUES (?, ?, ?, '2026-12-20 04:00:00')").params(ticket, stars, reporter.getId()).update();
    }

    private void reopened(long ticket, String visibility) {
        jdbc.sql("INSERT INTO ticket_event (ticket_id, action, to_status, actor_id, actor_role, visibility, created_at) VALUES (?, 'REOPEN', 'IN_REVIEW', ?, 'ROOT_USER', ?, '2026-12-21 04:00:00')")
                .params(ticket, reporter.getId(), visibility).update();
    }

    private static String card(JsonNode report, String code) {
        for (JsonNode card : report.path("cards")) {
            if (card.path("code").asString().equals(code)) {
                return card.path("value").asString();
            }
        }
        throw new AssertionError(code);
    }

    private JsonNode summary(Browser browser, String period) throws Exception {
        return browser.read(browser.get("/reports/summary" + period).andExpect(status().isOk()));
    }

    @Test
    void theNumbersAreRightForBothSides() throws Exception {
        long inside = ticket("INTERNAL", "2026-12-06 04:00:00", "2026-12-06 06:00:00");
        long fast = ticket("DATASOFT_DEV", "2026-12-07 04:00:00", "2026-12-07 08:00:00");
        long slow = ticket("DATASOFT_DEV", "2026-12-14 04:00:00", "2026-12-15 04:00:00");
        ticket("INTERNAL", "2026-12-15 04:00:00", null);
        // The last evening of November in UTC is the first day of December in Dhaka, and the other way round at the end.
        ticket("INTERNAL", "2026-11-30 18:30:00", null);
        ticket("INTERNAL", "2026-12-31 18:30:00", null);
        deadline(inside, 1, "HIGH", "2026-12-06 04:00:00", "2026-12-06 06:00:00", "MISSED");
        deadline(fast, 1, "HIGH", "2026-12-07 04:00:00", "2026-12-07 08:00:00", "MET");
        deadline(slow, 1, "HIGH", "2026-12-14 04:00:00", "2026-12-14 09:00:00", "MISSED");
        deadline(slow, 2, "HIGH", "2026-12-14 09:00:00", "2026-12-15 04:00:00", "MET");
        stars(inside, 1);
        stars(fast, 5);
        stars(slow, 4);
        reopened(inside, "CLIENT");
        reopened(slow, "BOTH");

        JsonNode mine = summary(logIn(supervisor), DECEMBER);
        assertThat(card(mine, "RECEIVED")).isEqualTo("5");
        // 2, 4 and 24 hours
        assertThat(card(mine, "TIME")).isEqualTo("10 h 0 min");
        assertThat(mine.path("cards").path(1).path("hint").asString()).isEqualTo("Middle value: 4 h 0 min");
        assertThat(card(mine, "LATE")).isEqualTo("2");
        assertThat(card(mine, "REOPENED")).isEqualTo("2");
        assertThat(card(mine, "STARS")).isEqualTo("3.3 of 5");
        assertThat(mine.path("inTimeByPriority").path(1).path("percentInTime").asInt()).isEqualTo(50);
        assertThat(mine.path("inTimeByPriority").path(0).path("percentInTime").isNull()).isTrue();
        assertThat(mine.path("chartTitle").asString()).isEqualTo("Who solved our tickets");
        // The week from Sunday, 6 December: one inside and one by Datasoft.
        JsonNode week = mine.path("byWeek").path(1);
        assertThat(week.path("weekStart").asString()).isEqualTo("2026-12-06");
        assertThat(week.path("values").toString()).isEqualTo("[{\"label\":\"Solved inside\",\"tickets\":1},{\"label\":\"Datasoft\",\"tickets\":1}]");

        // Datasoft never learns how the work inside the office goes (4.4).
        JsonNode theirs = summary(logIn(pm), DECEMBER);
        assertThat(card(theirs, "RECEIVED")).isEqualTo("2");
        assertThat(card(theirs, "TIME")).isEqualTo("14 h 0 min");
        assertThat(card(theirs, "LATE")).isEqualTo("1");
        assertThat(card(theirs, "REOPENED")).isEqualTo("1");
        assertThat(card(theirs, "STARS")).isEqualTo("4.5 of 5");
        assertThat(theirs.path("inTimeByPriority").path(1).path("tickets").asInt()).isEqualTo(3);
        assertThat(theirs.path("byWeek").path(1).path("values").path(0).path("label").asString()).isEqualTo(client.getName());
    }

    /** Solved inside, opened again and sent later: the first part stays private. */
    @Test
    void aTicketThatCameLaterBringsNothingFromInside() throws Exception {
        long ticket = ticket("DATASOFT_DEV", "2026-12-07 04:00:00", "2026-12-20 08:00:00");
        jdbc.sql("UPDATE ticket SET sent_to_datasoft_at = '2026-12-20 05:00:00' WHERE id = ?").param(ticket).update();
        deadline(ticket, 1, "NORMAL", "2026-12-07 04:00:00", "2026-12-08 04:00:00", "MISSED");
        deadline(ticket, 2, "NORMAL", "2026-12-20 05:00:00", "2026-12-20 08:00:00", "MET");
        stars(ticket, 1);
        reopened(ticket, "CLIENT");
        JsonNode report = summary(logIn(pm), DECEMBER);
        assertThat(card(report, "LATE") + card(report, "REOPENED") + card(report, "STARS")).isEqualTo("00No stars yet");
        assertThat(report.path("inTimeByPriority").path(2).path("percentInTime").asInt()).isEqualTo(100);
    }

    @Test
    void everyoneGetsOnlyTheOwnPart() throws Exception {
        ticket("DATASOFT_DEV", "2026-12-07 04:00:00", null);
        long company = client.getId();
        AppUser ownPm = pm;
        AppUser ownBoss = supervisor;
        newCompany();
        // The company of the request does not count for a client.
        assertThat(card(summary(logIn(supervisor), DECEMBER + "&clientId=" + company), "RECEIVED")).isEqualTo("0");
        assertThat(card(summary(logIn(person(Role.PROJECT_MANAGER, null)), DECEMBER), "RECEIVED")).isEqualTo("0");
        assertThat(card(summary(logIn(ownPm), DECEMBER), "RECEIVED")).isEqualTo("1");
        assertThat(card(summary(logIn(ownBoss), DECEMBER), "RECEIVED")).isEqualTo("1");
        Browser overall = logIn(person(Role.OVERALL_ADMIN, null));
        assertThat(card(summary(overall, DECEMBER + "&clientId=" + company), "RECEIVED")).isEqualTo("1");
        assertThat(card(summary(overall, DECEMBER + "&clientId=" + client.getId()), "RECEIVED")).isEqualTo("0");
        for (AppUser user : List.of(reporter, solver, analyzer, developer)) {
            logIn(user).get("/reports/summary" + DECEMBER).andExpect(status().isForbidden());
            logIn(user).get("/reports/summary/export" + DECEMBER + "&format=pdf").andExpect(status().isForbidden());
        }
        overall.get("/reports/summary?from=2026-12-31&to=2026-12-01").andExpect(status().is(422));
        overall.get("/reports/summary?from=2020-01-01&to=2026-12-01").andExpect(status().is(422));
        overall.get("/reports/summary?from=x&to=2026-12-01").andExpect(status().isBadRequest());
    }

    // ---- by developer

    private void work(long ticket, AppUser who, String assigned, String ended) {
        jdbc.sql("INSERT INTO ticket_assignment (ticket_id, developer_id, work_status, assigned_by, assigned_at, ended_at) VALUES (?, ?, 'DONE', ?, ?, ?)")
                .params(ticket, who.getId(), pm.getId(), assigned, ended).update();
    }

    @Test
    void theReportByDeveloperIsOnlyForThePm() throws Exception {
        AppUser second = person(Role.DEVELOPER, null);
        long one = ticket("DATASOFT_DEV", "2026-12-07 04:00:00", "2026-12-07 08:00:00");
        long two = ticket("DATASOFT_DEV", "2026-12-14 04:00:00", "2026-12-15 04:00:00");
        work(one, developer, "2026-12-07 05:00:00", null);
        // The first try is over, the second one counts.
        work(two, developer, "2026-12-14 04:00:00", "2026-12-14 10:00:00");
        work(two, second, "2026-12-14 10:00:00", null);
        deadline(two, 1, "HIGH", "2026-12-14 05:00:00", "2026-12-14 09:00:00", "MISSED");
        JsonNode rows = logInAndRead(pm);
        assertThat(rows).hasSize(2);
        for (JsonNode row : rows) {
            boolean first = row.path("developerId").asLong() == developer.getId();
            assertThat(row.path("solved").asInt()).isEqualTo(1);
            assertThat(row.path("averageTime").asString()).isEqualTo(first ? "3 h 0 min" : "18 h 0 min");
            assertThat(row.path("late").asInt()).isEqualTo(first ? 1 : 0);
        }
        logIn(person(Role.PROJECT_MANAGER, null)).get("/reports/developers" + DECEMBER).andExpect(jsonPath("$", hasSize(0)));
        // Also when an administrator gives the right to another role.
        jdbc.sql("INSERT INTO role_permission (role, permission_code) VALUES ('DATASOFT_ADMIN', 'REPORT_DEVELOPER')").update();
        try {
            logIn(datasoftAdmin).get("/reports/developers" + DECEMBER).andExpect(status().isForbidden());
            byte[] file = logIn(datasoftAdmin).get("/reports/summary/export" + DECEMBER + "&format=xlsx").andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            assertThat(ReportText.read("xlsx", file)).doesNotContain(developer.getFullName());
        } finally {
            jdbc.sql("DELETE FROM role_permission WHERE role = 'DATASOFT_ADMIN' AND permission_code = 'REPORT_DEVELOPER'").update();
        }
    }

    /** Two rounds: only the one who did the work before the client opened the ticket again is counted. */
    @Test
    void openedAgainCountsForTheLastWorkOnly() throws Exception {
        AppUser second = person(Role.DEVELOPER, null);
        long ticket = ticket("DATASOFT_DEV", "2026-12-07 04:00:00", null);
        work(ticket, developer, "2026-12-07 05:00:00", "2026-12-10 04:00:00");
        // The step that opens it again also ends the work.
        work(ticket, second, "2026-12-10 04:00:00", "2026-12-21 04:00:00");
        reopened(ticket, "BOTH");
        JsonNode rows = logInAndRead(pm);
        assertThat(rows).hasSize(1);
        assertThat(rows.path(0).path("fullName").asString()).isEqualTo(second.getFullName());
        assertThat(rows.path(0).path("reopened").asInt()).isEqualTo(1);
    }

    /** One client chosen: also the developers and the heading of the file are only about this client. */
    @Test
    void oneClientMeansTheWholeReport() throws Exception {
        work(ticket("DATASOFT_DEV", "2026-12-07 04:00:00", "2026-12-07 08:00:00"), developer, "2026-12-07 05:00:00", null);
        String own = client.getName();
        String mine = "&clientId=" + client.getId();
        AppUser first = pm;
        newCompany();
        String other = "&clientId=" + client.getId();
        Browser browser = logIn(first);
        browser.get("/reports/developers" + DECEMBER + mine).andExpect(jsonPath("$", hasSize(1)));
        browser.get("/reports/developers" + DECEMBER + other).andExpect(jsonPath("$", hasSize(0)));
        assertThat(file(browser, mine)).contains(own, developer.getFullName());
        // The name of a company without own tickets stays unknown.
        assertThat(file(browser, other)).doesNotContain(client.getName(), developer.getFullName());
    }

    private String file(Browser browser, String more) throws Exception {
        return ReportText.read("xlsx", browser.get("/reports/summary/export" + DECEMBER + more + "&format=xlsx").andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    /** The ticket went to another PM, but the team still has the first one. */
    @Test
    void aPmSeesTicketsThatWereHandedOver() throws Exception {
        long ticket = ticket("DATASOFT_DEV", "2026-12-07 04:00:00", null);
        AppUser next = person(Role.PROJECT_MANAGER, null);
        jdbc.sql("UPDATE ticket SET pm_id = ? WHERE id = ?").params(next.getId(), ticket).update();
        assertThat(card(summary(logIn(next), DECEMBER), "RECEIVED")).isEqualTo("1");
    }

    @Test
    void lettersThatThePdfCannotShowAreNotLostSilently() throws Exception {
        ticket("DATASOFT_DEV", "2026-12-07 04:00:00", null);
        jdbc.sql("UPDATE client SET name = ? WHERE id = ?").params("\u09ac\u09bf " + client.getId(), client.getId()).update();
        byte[] pdf = logIn(pm).get("/reports/summary/export" + DECEMBER + "&format=pdf").andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(ReportText.read("pdf", pdf)).contains("?? " + client.getId(), "The Excel file has all letters.");
    }

    private JsonNode logInAndRead(AppUser user) throws Exception {
        Browser browser = logIn(user);
        return browser.read(browser.get("/reports/developers" + DECEMBER).andExpect(status().isOk()));
    }

    // ---- files

    /** A cell that starts with =, +, - or @ could run as a formula on the computer of the reader. */
    @Test
    void aNameNeverBecomesAFormula() throws Exception {
        List<String> bad = List.of("=1+1", "+1+1", "-1+1", "@SUM(A1)");
        List<AppUser> people = new ArrayList<>();
        for (String name : bad) {
            AppUser one = person(Role.DEVELOPER, null);
            jdbc.sql("UPDATE app_user SET full_name = ? WHERE id = ?").params(name, one.getId()).update();
            people.add(one);
        }
        jdbc.sql("UPDATE client SET name = ? WHERE id = ?").params("=HYPERLINK(\"http://evil.example\")" + client.getId(), client.getId()).update();
        long ticket = ticket("DATASOFT_DEV", "2026-12-07 04:00:00", "2026-12-07 08:00:00");
        people.forEach(one -> work(ticket, one, "2026-12-07 05:00:00", null));
        byte[] file = logIn(pm).get("/reports/summary/export" + DECEMBER + "&format=xlsx").andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"uir-report-2026-12-01-2026-12-31.xlsx\"")).andReturn().getResponse().getContentAsByteArray();
        List<String> found = new ArrayList<>();
        try (XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(file))) {
            book.sheetIterator().forEachRemaining(sheet -> sheet.forEach(row -> row.forEach(cell -> {
                assertThat(cell.getCellType()).isNotEqualTo(CellType.FORMULA);
                if (cell.getCellType() == CellType.STRING && isRisky(cell)) {
                    assertThat(cell.getCellStyle().getQuotePrefixed()).as(cell.getStringCellValue()).isTrue();
                    found.add(cell.getStringCellValue());
                }
            })));
        }
        assertThat(found).containsAll(bad).anyMatch(text -> text.startsWith("=HYPERLINK"));
    }

    private static boolean isRisky(Cell cell) {
        String text = cell.getStringCellValue();
        return !text.isEmpty() && "=+-@".indexOf(text.charAt(0)) >= 0;
    }

    @Test
    void thePdfHasTheSameNumbers() throws Exception {
        ticket("INTERNAL", "2026-12-06 04:00:00", "2026-12-06 06:00:00");
        byte[] file = logIn(supervisor).get("/reports/summary/export" + DECEMBER + "&format=pdf").andExpect(status().isOk()).andExpect(header().string("Content-Type", "application/pdf"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(ReportText.read("pdf", file)).contains("Report from 2026-12-01 to 2026-12-31", "Tickets came in", "2 h 0 min", "Solved inside").doesNotContain("By developer");
    }
}
