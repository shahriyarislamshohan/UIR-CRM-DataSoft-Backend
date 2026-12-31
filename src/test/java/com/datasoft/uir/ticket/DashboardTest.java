package com.datasoft.uir.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.ticket.api.TicketGroup;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** UC23, UC24 and the lines of "Done when" of phase 11 about lists. */
class DashboardTest extends TicketFlow {

    private final Map<Role, Browser> browsers = new LinkedHashMap<>();

    @BeforeEach
    void company() throws Exception {
        newCompany();
        linkDatasoft();
        for (AppUser user : List.of(reporter, supervisor, solver, clientAdmin, analyzer, pm, developer, datasoftAdmin, person(Role.OVERALL_ADMIN, null))) {
            browsers.put(user.getRole(), logIn(user));
        }
    }

    private Browser as(Role role) {
        return browsers.get(role);
    }

    private String sent(String title) throws Exception {
        String ticketNo = submit(as(Role.ROOT_USER), title);
        act(as(Role.CLIENT_SUPERVISOR), ticketNo, "start-review", "");
        act(as(Role.CLIENT_SUPERVISOR), ticketNo, "send-to-datasoft", "\"productId\":" + product.getId()).andExpect(status().isOk());
        return ticketNo;
    }

    private String withPm(String title) throws Exception {
        String ticketNo = sent(title);
        act(as(Role.ISSUE_ANALYZER), ticketNo, "route-to-pm", "\"teamId\":" + team + ",\"pmId\":" + pm.getId()).andExpect(status().isOk());
        return ticketNo;
    }

    private String planned(String title) throws Exception {
        String ticketNo = withPm(title);
        act(as(Role.PROJECT_MANAGER), ticketNo, "plan", "\"priority\":\"HIGH\",\"developerIds\":[" + developer.getId() + "]").andExpect(status().isOk());
        return ticketNo;
    }

    private JsonNode dashboard(Role role) throws Exception {
        return as(role).read(as(role).get("/dashboard").andExpect(status().isOk()));
    }

    private static long card(JsonNode dashboard, String code) {
        for (JsonNode card : dashboard.path("cards")) {
            if (card.path("code").asString().equals(code)) {
                return card.path("value").asLong();
            }
        }
        throw new AssertionError("No card " + code);
    }

    /** One ticket in many places. */
    private void many() throws Exception {
        submit(as(Role.ROOT_USER), "New");
        String asked = submit(as(Role.ROOT_USER), "Asked");
        act(as(Role.CLIENT_SUPERVISOR), asked, "start-review", "");
        act(as(Role.CLIENT_SUPERVISOR), asked, "ask-reporter", "\"question\":\"Which?\"").andExpect(status().isOk());
        String inside = submit(as(Role.ROOT_USER), "Inside");
        act(as(Role.CLIENT_SUPERVISOR), inside, "start-review", "");
        act(as(Role.CLIENT_SUPERVISOR), inside, "assign-solver", "\"solverId\":" + solver.getId() + ",\"priority\":\"HIGH\"").andExpect(status().isOk());
        sent("To route");
        withPm("To plan");
        String late = planned("Late");
        jdbc.sql("UPDATE ticket_deadline SET started_at = '2026-12-01', remind_50_at = '2026-12-01', remind_75_at = '2026-12-01', due_at = '2026-12-02' WHERE ticket_id = (SELECT id FROM ticket WHERE ticket_no = ?)")
                .param(late).update();
        jdbc.sql("UPDATE ticket SET due_at = '2026-12-02' WHERE ticket_no = ?").param(late).update();
        String done = planned("To check");
        act(as(Role.DEVELOPER), done, "set-work-status", "\"workStatus\":\"DONE\",\"note\":\"n\"").andExpect(status().isOk());
        String solved = planned("Solved");
        act(as(Role.DEVELOPER), solved, "set-work-status", "\"workStatus\":\"DONE\",\"note\":\"n\"").andExpect(status().isOk());
        act(as(Role.PROJECT_MANAGER), solved, "approve-fix", "\"publicNote\":\"Fixed\"").andExpect(status().isOk());
        String general = sent("General");
        act(as(Role.ISSUE_ANALYZER), general, "route-to-general", "\"datasoftAdminId\":" + datasoftAdmin.getId()).andExpect(status().isOk());
        String waiting = planned("Waiting");
        act(as(Role.ISSUE_ANALYZER), waiting, "ask-client", "\"question\":\"When?\"").andExpect(status().isOk());
        String closed = submit(as(Role.ROOT_USER), "Closed");
        act(as(Role.CLIENT_SUPERVISOR), closed, "start-review", "");
        act(as(Role.CLIENT_SUPERVISOR), closed, "reject", "\"reason\":\"No\"").andExpect(status().isOk());
    }

    @Test
    void everyRoleSeesItsOwnNumbers() throws Exception {
        many();
        JsonNode root = dashboard(Role.ROOT_USER);
        assertThat(List.of(card(root, "OPEN"), card(root, "REPORTER_MUST_ANSWER"), card(root, "TO_TRY"))).containsExactly(10L, 1L, 1L);
        JsonNode boss = dashboard(Role.CLIENT_SUPERVISOR);
        assertThat(List.of(card(boss, "TO_REVIEW"), card(boss, "INSIDE"), card(boss, "AT_DATASOFT"), card(boss, "CLIENT_MUST_ANSWER"), card(boss, "LATE"), card(boss, "TO_CLOSE")))
                .containsExactly(1L, 1L, 6L, 1L, 1L, 1L);
        assertThat(card(dashboard(Role.INTERNAL_SOLVER), "MY_TASKS")).isEqualTo(1);
        JsonNode clientBoss = dashboard(Role.CLIENT_ADMIN);
        assertThat(List.of(card(clientBoss, "OPEN"), card(clientBoss, "LATE"), card(clientBoss, "USERS"))).containsExactly(10L, 1L, 4L);
        JsonNode sadia = dashboard(Role.ISSUE_ANALYZER);
        assertThat(List.of(card(sadia, "TO_ROUTE"), card(sadia, "WAITING_FOR_CLIENT"), card(sadia, "RETURNED"), card(sadia, "UNREAD_CHATS"))).containsExactly(1L, 1L, 0L, 0L);
        JsonNode arif = dashboard(Role.PROJECT_MANAGER);
        assertThat(List.of(card(arif, "TO_PLAN"), card(arif, "TO_CHECK"), card(arif, "IN_WORK"), card(arif, "MY_LATE"))).containsExactly(1L, 1L, 2L, 1L);
        assertThat(arif.path("work")).hasSize(2);
        assertThat(arif.path("work").path(0).path("developers").path(0).asString()).isEqualTo(developer.getFullName());
        assertThat(arif.path("workload").path(0).path("openTickets").asInt()).isEqualTo(2);
        assertThat(arif.path("work").path(0).path("waiting")).isEmpty();
        assertThat(dashboard(Role.DEVELOPER).path("cards")).isEmpty();
    }

    /** The other one goes on, so the ticket is still in progress. The PM must see who is stuck. */
    @Test
    void thePmSeesWhoWaits() throws Exception {
        String ticketNo = withPm("Two people");
        AppUser other = person(Role.DEVELOPER, null);
        jdbc.sql("INSERT INTO team_member (team_id, developer_id) VALUES (?, ?)").params(team, other.getId()).update();
        act(as(Role.PROJECT_MANAGER), ticketNo, "plan", "\"priority\":\"HIGH\",\"developerIds\":[" + developer.getId() + "," + other.getId() + "]").andExpect(status().isOk());
        act(logIn(other), ticketNo, "set-work-status", "\"workStatus\":\"WORKING\"").andExpect(status().isOk());
        act(as(Role.DEVELOPER), ticketNo, "set-work-status", "\"workStatus\":\"PENDING\",\"pendingReason\":\"WAITING_ACCESS\",\"note\":\"n\"").andExpect(status().isOk());
        JsonNode row = dashboard(Role.PROJECT_MANAGER).path("work").path(0);
        assertThat(row.path("ticket").path("status").asString()).isEqualTo("IN_PROGRESS");
        assertThat(row.path("developers")).hasSize(2);
        assertThat(row.path("waiting")).hasSize(1);
        assertThat(row.path("waiting").path(0).asString()).isEqualTo(developer.getFullName());
        assertThat(jdbc.sql("SELECT title FROM notification WHERE user_id = ? ORDER BY id DESC LIMIT 1").param(pm.getId()).query(String.class).single())
                .endsWith(" paused " + ticketNo + ": Waiting for access");
    }

    /** A solved ticket stays visible for the supervisor after it is closed. A rejected one was not solved, and a reopened one is open again. */
    @Test
    void theSupervisorSeesWhatWasSolved() throws Exception {
        many();
        assertThat(card(dashboard(Role.CLIENT_SUPERVISOR), "DONE")).isZero();
        List<String> closed = new ArrayList<>();
        for (String title : List.of("First", "Second")) {
            String ticketNo = planned(title);
            act(as(Role.DEVELOPER), ticketNo, "set-work-status", "\"workStatus\":\"DONE\",\"note\":\"n\"").andExpect(status().isOk());
            act(as(Role.PROJECT_MANAGER), ticketNo, "approve-fix", "\"publicNote\":\"Fixed\"").andExpect(status().isOk());
            act(as(Role.CLIENT_SUPERVISOR), ticketNo, "confirm-close", "").andExpect(status().isOk());
            closed.add(ticketNo);
        }
        JsonNode boss = dashboard(Role.CLIENT_SUPERVISOR);
        assertThat(card(boss, "DONE")).isEqualTo(2);
        assertThat(card(boss, "TO_CLOSE")).isEqualTo(1);
        JsonNode done = boss.path("sections").path(boss.path("sections").size() - 1);
        assertThat(done.path("code").asString()).isEqualTo("DONE");
        assertThat(List.of(done.path("tickets").path(0).path("ticketNo").asString(), done.path("tickets").path(1).path("ticketNo").asString())).isEqualTo(closed.reversed());
        as(Role.CLIENT_SUPERVISOR).get("/tickets?group=DONE").andExpect(jsonPath("$.total").value(2));
        act(as(Role.ROOT_USER), closed.getFirst(), "reopen", "\"reason\":\"Again\"").andExpect(status().isOk());
        assertThat(card(dashboard(Role.CLIENT_SUPERVISOR), "DONE")).isEqualTo(1);
    }

    /** The number on a card, the short list and the full list behind it are the same for everyone. */
    @Test
    void theNumbersFitToTheLists() throws Exception {
        many();
        for (Role role : browsers.keySet()) {
            JsonNode dashboard = dashboard(role);
            for (JsonNode card : dashboard.path("cards")) {
                if (!card.path("filter").isNull()) {
                    as(role).get("/tickets?" + card.path("filter").asString()).andExpect(jsonPath("$.total").value(card.path("value").asInt()));
                }
            }
            for (JsonNode section : dashboard.path("sections")) {
                assertThat(section.path("tickets").size()).as(role + " " + section.path("code")).isEqualTo((int) Math.min(6, section.path("total").asLong()));
                as(role).get("/tickets?" + section.path("filter").asString()).andExpect(jsonPath("$.total").value(section.path("total").asInt()));
            }
        }
    }

    /** With "the work goes on", a ticket can be closed before both administrators decided. */
    @Test
    void aDecisionForAClosedTicketIsNotForgotten() throws Exception {
        String ticketNo = sent("Disputed");
        jdbc.sql("INSERT INTO ticket_return (ticket_id, reason, returned_by, returned_at) SELECT id, 'R', ?, submitted_at FROM ticket WHERE ticket_no = ?").params(analyzer.getId(), ticketNo).update();
        jdbc.sql("""
                INSERT INTO ticket_dispute (ticket_id, return_id, stage, client_reason, opened_by, opened_at)
                SELECT t.id, r.id, 'ADMIN_DECISION', 'C', ?, t.submitted_at FROM ticket t JOIN ticket_return r ON r.ticket_id = t.id WHERE t.ticket_no = ?""").params(supervisor.getId(), ticketNo).update();
        jdbc.sql("UPDATE ticket SET status = 'CLOSED', closed_at = submitted_at, close_reason = 'AUTO' WHERE ticket_no = ?").param(ticketNo).update();
        JsonNode dashboard = dashboard(Role.CLIENT_ADMIN);
        assertThat(card(dashboard, "TO_DECIDE")).isEqualTo(1);
        assertThat(card(dashboard, "OPEN")).isZero();
        as(Role.CLIENT_ADMIN).get("/tickets?group=TO_DECIDE").andExpect(jsonPath("$.total").value(1));
    }

    /** A group can tell what a view hides: a question inside the client's office, or a dispute that is not for developers. */
    @Test
    void aGroupOfAnotherRoleIsRefused() throws Exception {
        many();
        for (Role role : browsers.keySet()) {
            Set<String> own = new HashSet<>();
            JsonNode dashboard = dashboard(role);
            for (String part : List.of("cards", "sections")) {
                dashboard.path(part).forEach(one -> own.add(one.path("filter").asString("")));
            }
            for (TicketGroup group : TicketGroup.values()) {
                as(role).get("/tickets?group=" + group).andExpect(status().is(own.contains("group=" + group) ? 200 : 400));
            }
        }
        for (String group : List.of("REPORTER_MUST_ANSWER", "NOT_CHECKED", "INSIDE")) {
            as(Role.ISSUE_ANALYZER).get("/tickets?group=" + group).andExpect(status().isBadRequest());
        }
        as(Role.DEVELOPER).get("/tickets?group=DISPUTED").andExpect(status().isBadRequest());
    }

    /** Datasoft had the ticket, gave it back, and now the client's own solver is late. That is not for Datasoft (4.4). */
    @Test
    void lateWorkInsideTheClientIsNotShownToDatasoft() throws Exception {
        String ticketNo = planned("Went back");
        jdbc.sql("UPDATE ticket_deadline SET started_at = '2026-12-01', remind_50_at = '2026-12-01', remind_75_at = '2026-12-01', due_at = '2026-12-02' WHERE ticket_id = (SELECT id FROM ticket WHERE ticket_no = ?)")
                .param(ticketNo).update();
        jdbc.sql("UPDATE ticket SET due_at = '2026-12-02', route = 'INTERNAL', status = 'WITH_INTERNAL_SOLVER', pm_id = NULL WHERE ticket_no = ?").param(ticketNo).update();
        assertThat(card(dashboard(Role.CLIENT_SUPERVISOR), "LATE")).isEqualTo(1);
        as(Role.CLIENT_SUPERVISOR).get("/tickets?q=" + ticketNo).andExpect(jsonPath("$.items[0].late").value(true));
        as(Role.ISSUE_ANALYZER).get("/tickets?q=" + ticketNo).andExpect(jsonPath("$.items[0].late").value(false)).andExpect(jsonPath("$.items[0].dueAt").isEmpty());
        as(Role.CLIENT_SUPERVISOR).get("/tickets/" + ticketNo).andExpect(jsonPath("$.dueAt").isNotEmpty());
        as(Role.ISSUE_ANALYZER).get("/tickets/" + ticketNo).andExpect(jsonPath("$.dueAt").isEmpty()).andExpect(jsonPath("$.late").value(false));
        as(Role.ISSUE_ANALYZER).get("/tickets?late=true&q=" + ticketNo).andExpect(jsonPath("$.total").value(0));
        as(Role.DATASOFT_ADMIN).get("/tickets?group=LATE&q=" + ticketNo).andExpect(jsonPath("$.total").value(0));
    }

    private List<String> steps(Role role, String ticketNo) throws Exception {
        List<String> line = new ArrayList<>();
        as(role).read(as(role).get("/tickets/" + ticketNo + "/tracking").andExpect(status().isOk())).path("steps").forEach(step -> line.add(step.path("label").asString() + " " + step.path("state").asString()));
        return line;
    }

    @Test
    void aPauseDoesNotTakeTheProgressBack() throws Exception {
        String ticketNo = planned("Pause");
        List<String> before = List.of("Submitted DONE", "Reviewed DONE", "With Datasoft NOW", "In Progress TODO", "Solved TODO", "Closed TODO");
        List<String> working = List.of("Submitted DONE", "Reviewed DONE", "With Datasoft DONE", "In Progress NOW", "Solved TODO", "Closed TODO");
        assertThat(steps(Role.ROOT_USER, ticketNo)).isEqualTo(before);
        act(as(Role.DEVELOPER), ticketNo, "set-work-status", "\"workStatus\":\"WORKING\"").andExpect(status().isOk());
        assertThat(steps(Role.ROOT_USER, ticketNo)).isEqualTo(working);
        act(as(Role.ISSUE_ANALYZER), ticketNo, "ask-client", "\"question\":\"When?\"").andExpect(status().isOk());
        assertThat(steps(Role.ROOT_USER, ticketNo)).isEqualTo(working);
        act(as(Role.CLIENT_SUPERVISOR), ticketNo, "answer-client", "\"answer\":\"Now\"").andExpect(status().isOk());
        act(as(Role.DEVELOPER), ticketNo, "set-work-status", "\"workStatus\":\"PENDING\",\"pendingReason\":\"OTHER\",\"note\":\"n\"").andExpect(jsonPath("$.status").value("ON_HOLD"));
        assertThat(steps(Role.ROOT_USER, ticketNo)).isEqualTo(working);
        assertThat(steps(Role.PROJECT_MANAGER, ticketNo)).isEqualTo(working);
    }

    // ---- search and filters (UC24)

    @Test
    void aFilterNeverOpensAnotherCompany() throws Exception {
        sent("Own");
        String own = "/tickets?clientId=" + client.getId();
        String product = "/tickets?productId=" + this.product.getId();
        Browser analyst = as(Role.ISSUE_ANALYZER);
        for (String path : List.of(own, product)) {
            as(Role.CLIENT_SUPERVISOR).get(path).andExpect(jsonPath("$.total").value(1));
            analyst.get(path).andExpect(jsonPath("$.total").value(1));
        }
        newCompany();
        Browser stranger = logIn(supervisor);
        for (String path : List.of(own, product)) {
            stranger.get(path).andExpect(jsonPath("$.total").value(0));
        }
        analyst.get("/tickets?clientId=" + client.getId()).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void searchFindsOnlyOwnTickets() throws Exception {
        submit(as(Role.ROOT_USER), "Salary list 100% wrong");
        as(Role.CLIENT_SUPERVISOR).get("/tickets?q=salary").andExpect(jsonPath("$.total").value(1));
        as(Role.CLIENT_SUPERVISOR).get("/tickets?q=100%").andExpect(jsonPath("$.total").value(1));
        as(Role.CLIENT_SUPERVISOR).get("/tickets?q=1_0").andExpect(jsonPath("$.total").value(0));
        as(Role.CLIENT_SUPERVISOR).get("/tickets?q=' OR 1=1").andExpect(jsonPath("$.total").value(0));
        // Not sent, so Datasoft finds nothing. Another company neither.
        as(Role.ISSUE_ANALYZER).get("/tickets?q=salary").andExpect(jsonPath("$.total").value(0));
        newCompany();
        logIn(supervisor).get("/tickets?q=salary").andExpect(jsonPath("$.total").value(0));
        as(Role.CLIENT_SUPERVISOR).get("/tickets?sort=t.id;DROP").andExpect(status().isBadRequest());
    }

    @Test
    void theListCanBeSortedByEveryColumn() throws Exception {
        submit(as(Role.ROOT_USER), "Bravo");
        submit(as(Role.ROOT_USER), "Alpha");
        sent("Charlie");
        for (String sort : List.of("TITLE", "CLIENT", "STATUS", "PRIORITY", "DEADLINE", "NEWEST", "OLDEST", "UPDATED")) {
            for (boolean turned : new boolean[] {false, true}) {
                as(Role.CLIENT_SUPERVISOR).get("/tickets?sort=" + sort + "&turned=" + turned).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(3)));
            }
        }
        as(Role.CLIENT_SUPERVISOR).get("/tickets?sort=TITLE").andExpect(jsonPath("$.items[0].title").value("Alpha"));
        as(Role.CLIENT_SUPERVISOR).get("/tickets?sort=TITLE&turned=true").andExpect(jsonPath("$.items[0].title").value("Charlie"));
        as(Role.CLIENT_SUPERVISOR).get("/tickets?sort=STATUS").andExpect(jsonPath("$.items[2].title").value("Charlie"));
    }

    /** The filters show only what is in the own tickets. The products of a company are not for everyone. */
    @Test
    void theFiltersOfferOnlyOwnProductsAndClients() throws Exception {
        as(Role.ISSUE_ANALYZER).get("/ticket-filters").andExpect(jsonPath("$.products", hasSize(0))).andExpect(jsonPath("$.clients", hasSize(0)));
        sent("Sent");
        String own = client.getName();
        as(Role.ISSUE_ANALYZER).get("/ticket-filters").andExpect(jsonPath("$.products", hasSize(1))).andExpect(jsonPath("$.clients[0].name").value(own));
        newCompany();
        logIn(supervisor).get("/ticket-filters").andExpect(status().isOk()).andExpect(content().string(not(containsString(own))));
    }

    // ---- fast enough

    private static String sql(String table, String columns, String values, String where) {
        String digits = "(SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9)";
        return "INSERT INTO " + table + " (" + columns + ") SELECT " + values + " FROM (SELECT a.n + 10 * b.n + 100 * c.n + 1000 * d.n + 10000 * e.n AS i FROM " + digits + " a, " + digits + " b, " + digits
                + " c, " + digits + " d, " + digits + " e) x" + where;
    }

    /** 100,000 tickets of one company, most of them closed. All of it is deleted at the end, so the other tests stay fast. */
    @Test
    void withAHundredThousandTicketsEveryAnswerTakesLessThanASecond() throws Exception {
        try {
            jdbc.sql(sql("ticket", "ticket_no, client_id, client_product_id, title, description, reported_urgency, priority, status, route, reporter_id, supervisor_id, analyzer_id, team_id, pm_id, "
                    + "submitted_at, sent_to_datasoft_at, solved_at, closed_at, close_reason, waiting_since, due_at",
                    "CONCAT('BIG-', x.i), ?, ?, CONCAT('Problem number ', x.i), 'D', ELT(1 + x.i % 4, 'CRITICAL', 'HIGH', 'NORMAL', 'LOW'), 'HIGH', IF(x.i % 20 = 0, 'IN_PROGRESS', 'CLOSED'), 'DATASOFT_DEV', "
                            + "?, ?, ?, ?, ?, '2026-01-01' + INTERVAL x.i * 5 MINUTE, '2026-01-01' + INTERVAL x.i * 5 MINUTE, IF(x.i % 20 = 0, NULL, '2026-01-02' + INTERVAL x.i * 5 MINUTE), "
                            + "IF(x.i % 20 = 0, NULL, '2026-01-02' + INTERVAL x.i * 5 MINUTE), IF(x.i % 20 = 0, NULL, 'CONFIRMED'), '2026-01-01', IF(x.i % 20 = 0, '2027-01-05', NULL)", ""))
                    .params(client.getId(), product.getId(), reporter.getId(), supervisor.getId(), analyzer.getId(), team, pm.getId()).update();
            jdbc.sql("""
                    INSERT INTO ticket_deadline (ticket_id, cycle_no, priority, clock_type, started_at, remind_50_at, remind_75_at, due_at, state, created_by, ended_at)
                    SELECT id, 1, 'HIGH', 'WORKING', submitted_at, submitted_at, submitted_at, submitted_at + INTERVAL 2 DAY, IF(solved_at IS NULL, 'ACTIVE', 'MET'), ?, solved_at
                    FROM ticket WHERE ticket_no LIKE 'BIG-%'""").param(supervisor.getId()).update();
            jdbc.sql("""
                    INSERT INTO ticket_assignment (ticket_id, developer_id, work_status, assigned_by, assigned_at)
                    SELECT id, ?, IF(solved_at IS NULL, 'WORKING', 'DONE'), ?, submitted_at FROM ticket
                    WHERE ticket_no LIKE 'BIG-%' AND (solved_at IS NOT NULL OR SUBSTRING(ticket_no, 5) % 400 = 0)""").params(developer.getId(), pm.getId()).update();
            jdbc.sql("INSERT INTO chat_message (ticket_id, channel, sender_id, client_msg_id, body, created_at) SELECT id, 'CLIENT_DATASOFT', ?, UUID(), 'Hello', submitted_at FROM ticket WHERE ticket_no LIKE 'BIG-%'")
                    .param(supervisor.getId()).update();
            // Real use has numbers about the tables. Right after a big insert, MySQL does not know them yet.
            jdbc.sql("ANALYZE TABLE ticket, ticket_deadline, ticket_assignment, chat_message").query(row -> {
            });
            Map<String, Long> slow = new LinkedHashMap<>();
            for (Role role : browsers.keySet()) {
                List<String> paths = role == Role.DEVELOPER ? List.of("/my-work", "/tickets")
                        : List.of("/dashboard", "/tickets?size=100", "/tickets?sort=PRIORITY", "/tickets?sort=TITLE&status=CLOSED", "/tickets?q=number 99", "/tickets?late=true", "/ticket-filters", "/chats");
                for (String path : paths) {
                    time(role, path, slow);
                }
            }
            for (Role role : List.of(Role.CLIENT_SUPERVISOR, Role.PROJECT_MANAGER, Role.OVERALL_ADMIN)) {
                time(role, "/reports/summary?from=2026-06-01&to=2026-06-30", slow);
            }
            time(Role.PROJECT_MANAGER, "/reports/developers?from=2026-06-01&to=2026-06-30", slow);
            time(Role.OVERALL_ADMIN, "/admin/audit-log?size=100", slow);
            assertThat(slow).isEmpty();
        } finally {
            for (String table : List.of("chat_message", "ticket_assignment", "ticket_deadline")) {
                jdbc.sql("DELETE x FROM " + table + " x JOIN ticket t ON t.id = x.ticket_id WHERE t.ticket_no LIKE 'BIG-%'").update();
            }
            jdbc.sql("DELETE FROM ticket WHERE ticket_no LIKE 'BIG-%'").update();
        }
    }

    /** The second answer counts. The first one also loads classes. */
    private void time(Role role, String path, Map<String, Long> slow) {
        long took = 0;
        for (int i = 0; i < 2; i++) {
            long start = System.nanoTime();
            try {
                as(role).get(path).andExpect(status().isOk());
            } catch (Exception e) {
                throw new AssertionError(role + " " + path, e);
            }
            took = (System.nanoTime() - start) / 1_000_000;
        }
        if (took >= 1000) {
            slow.put(role + " " + path, took);
        }
    }

    /** 40 rows need as many queries as 5 rows. */
    @Test
    void aLongListNeedsNoMoreQueriesThanAShortOne() throws Exception {
        for (int i = 0; i < 40; i++) {
            String ticketNo = "ROW-" + client.getId() + "-" + i;
            AppUser[] people = {person(Role.ROOT_USER, client), person(Role.DEVELOPER, null)};
            jdbc.sql("""
                    INSERT INTO ticket (ticket_no, client_id, client_product_id, title, description, reported_urgency, status, route, reporter_id, supervisor_id, analyzer_id, team_id, pm_id,
                                        submitted_at, sent_to_datasoft_at, waiting_since)
                    VALUES (?, ?, ?, 'T', 'D', 'HIGH', 'IN_PROGRESS', 'DATASOFT_DEV', ?, ?, ?, ?, ?, '2026-12-01', '2026-12-01', '2026-12-01')""")
                    .params(ticketNo, client.getId(), product.getId(), people[0].getId(), supervisor.getId(), analyzer.getId(), team, pm.getId()).update();
            jdbc.sql("INSERT INTO ticket_assignment (ticket_id, developer_id, assigned_by, assigned_at) SELECT id, ?, ?, '2026-12-01' FROM ticket WHERE ticket_no = ?")
                    .params(people[1].getId(), pm.getId(), ticketNo).update();
            jdbc.sql("INSERT INTO chat_message (ticket_id, channel, sender_id, client_msg_id, body, created_at) SELECT id, 'PM_DEVELOPER', ?, UUID(), 'Hello', '2026-12-01' FROM ticket WHERE ticket_no = ?")
                    .params(people[1].getId(), ticketNo).update();
        }
        Statistics statistics = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            for (Role role : List.of(Role.PROJECT_MANAGER, Role.CLIENT_SUPERVISOR, Role.OVERALL_ADMIN)) {
                for (String path : List.of("/tickets", "/chats")) {
                    long few = queries(statistics, role, path + "?size=5");
                    assertThat(queries(statistics, role, path + "?size=40")).as(role + " " + path).isLessThanOrEqualTo(few + 1).isLessThan(25);
                }
            }
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    private long queries(Statistics statistics, Role role, String path) throws Exception {
        as(role).get(path).andExpect(status().isOk());
        statistics.clear();
        as(role).get(path).andExpect(status().isOk());
        return statistics.getPrepareStatementCount();
    }
}
