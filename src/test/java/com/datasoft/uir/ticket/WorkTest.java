package com.datasoft.uir.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/** UC14 to UC17, and the lines of "Done when" of phase 6. */
class WorkTest extends TicketFlow {

    private Browser root;
    private Browser boss;
    private Browser sadia;
    private Browser arif;
    private Browser rakib;
    private Browser kamrul;
    private AppUser second;

    @BeforeEach
    void company() throws Exception {
        newCompany();
        linkDatasoft();
        second = person(Role.DEVELOPER, null);
        jdbc.sql("INSERT INTO team_member (team_id, developer_id) VALUES (?, ?)").params(team, second.getId()).update();
        root = logIn(reporter);
        boss = logIn(supervisor);
        sadia = logIn(analyzer);
        arif = logIn(pm);
        rakib = logIn(developer);
        kamrul = logIn(datasoftAdmin);
    }

    private String sent() throws Exception {
        String ticketNo = submit(root, "SMS is late");
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "send-to-datasoft", "\"productId\":" + product.getId()).andExpect(status().isOk());
        return ticketNo;
    }

    private String withThePm() throws Exception {
        String ticketNo = sent();
        act(sadia, ticketNo, "route-to-pm", "\"teamId\":" + team + ",\"pmId\":" + pm.getId()).andExpect(status().isOk());
        return ticketNo;
    }

    private String planned(AppUser... developers) throws Exception {
        String ticketNo = withThePm();
        act(arif, ticketNo, "plan", "\"priority\":\"HIGH\"," + ids(developers)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PLANNED"));
        return ticketNo;
    }

    private static String ids(AppUser... developers) {
        List<String> ids = new ArrayList<>();
        for (AppUser developer : developers) {
            ids.add(String.valueOf(developer.getId()));
        }
        return "\"developerIds\":[" + String.join(",", ids) + "]";
    }

    private ResultActions work(Browser browser, String ticketNo, String status, String more) throws Exception {
        return act(browser, ticketNo, "set-work-status", "\"workStatus\":\"" + status + "\"" + more);
    }

    private String general() throws Exception {
        String ticketNo = sent();
        act(sadia, ticketNo, "route-to-general", "\"datasoftAdminId\":" + datasoftAdmin.getId()).andExpect(status().isOk());
        return ticketNo;
    }

    private List<String> titles(AppUser user) {
        return jdbc.sql("SELECT title FROM notification WHERE user_id = ? ORDER BY id").param(user.getId()).query(String.class).list();
    }

    private long workOf(String ticketNo, AppUser user) {
        return jdbc.sql("SELECT a.id FROM ticket_assignment a JOIN ticket t ON t.id = a.ticket_id WHERE t.ticket_no = ? AND a.developer_id = ? AND a.ended_at IS NULL")
                .params(ticketNo, user.getId()).query(Long.class).single();
    }

    private String deadlines(String ticketNo) {
        return String.join(",", jdbc.sql("SELECT d.state FROM ticket_deadline d JOIN ticket t ON t.id = d.ticket_id WHERE t.ticket_no = ? ORDER BY d.cycle_no")
                .param(ticketNo).query(String.class).list());
    }

    // ---- plan (UC14)

    @Test
    void onlyActiveDevelopersOfTheTeamCanGetTheWork() throws Exception {
        String ticketNo = withThePm();
        AppUser stranger = person(Role.DEVELOPER, null);
        act(arif, ticketNo, "plan", "\"priority\":\"HIGH\"," + ids(developer, stranger)).andExpect(status().is(422))
                .andExpect(jsonPath("$.detail").value("Please choose only active developers of this team."));
        act(arif, ticketNo, "plan", "\"priority\":\"HIGH\"," + ids(analyzer)).andExpect(status().is(422));
        act(arif, ticketNo, "plan", "\"priority\":\"LOW\"," + ids(developer)).andExpect(status().is(422));
        act(arif, ticketNo, "plan", "\"priority\":\"HIGH\",\"developerIds\":[]").andExpect(status().isBadRequest());
        jdbc.sql("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?").param(second.getId()).update();
        act(arif, ticketNo, "plan", "\"priority\":\"HIGH\"," + ids(second)).andExpect(status().is(422));
        assertThat(column(ticketNo, "status")).isEqualTo("WITH_DATASOFT");
        act(arif, ticketNo, "plan", "\"priority\":\"HIGH\"," + ids(developer)).andExpect(status().isOk());
        act(arif, ticketNo, "change-assignees", ids(stranger)).andExpect(status().is(422));
    }

    @Test
    void theWorkloadIsOnlyForThePmOfTheTeam() throws Exception {
        String late = planned(developer);
        planned(developer);
        String solved = planned(developer, second);
        jdbc.sql("UPDATE ticket SET status = 'SOLVED' WHERE ticket_no = ?").param(solved).update();
        jdbc.sql("UPDATE ticket_deadline SET started_at = '2026-12-01', remind_50_at = '2026-12-01', remind_75_at = '2026-12-01', due_at = '2026-12-02' WHERE ticket_id = (SELECT id FROM ticket WHERE ticket_no = ?)")
                .param(late).update();
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, '2026-12-30', '2026-12-31')").param(second.getId()).update();
        String path = "/teams/" + team + "/workload";
        arif.get(path).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.developerId == " + developer.getId() + ")].openTickets").value(2))
                .andExpect(jsonPath("$[?(@.developerId == " + developer.getId() + ")].late").value(1))
                .andExpect(jsonPath("$[?(@.developerId == " + second.getId() + ")].openTickets").value(0))
                .andExpect(jsonPath("$[?(@.developerId == " + second.getId() + ")].onLeave").value(true));
        logIn(person(Role.OVERALL_ADMIN, null)).get(path).andExpect(status().isOk());
        logIn(person(Role.PROJECT_MANAGER, null)).get(path).andExpect(status().isNotFound());
        for (Browser other : List.of(boss, sadia, rakib, kamrul)) {
            other.get(path).andExpect(status().isForbidden());
        }
        // The same list is in the form of the ticket, and only there where someone may plan.
        arif.get("/tickets/" + late + "/choices").andExpect(jsonPath("$.developers", hasSize(2)));
        for (Browser other : List.of(root, boss, sadia, rakib, kamrul)) {
            other.get("/tickets/" + late + "/choices").andExpect(status().isOk()).andExpect(jsonPath("$.developers", hasSize(0)));
        }
    }

    @Test
    void thePmMovesTheDeadlineWithAReason() throws Exception {
        String ticketNo = planned(developer);
        act(arif, ticketNo, "change-deadline", "\"dueAt\":\"2026-12-29T09:00:00Z\",\"reason\":\"Late\"").andExpect(status().is(422));
        act(arif, ticketNo, "change-deadline", "\"dueAt\":\"2027-01-03T11:00:00Z\"").andExpect(status().isBadRequest());
        act(sadia, ticketNo, "change-deadline", "\"dueAt\":\"2027-01-03T11:00:00Z\",\"reason\":\"x\"").andExpect(status().isForbidden());
        act(arif, ticketNo, "change-deadline", "\"dueAt\":\"2027-01-03T11:00:00Z\",\"reason\":\"The part comes later\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.priority").value("HIGH"));
        assertThat(deadlines(ticketNo)).isEqualTo("REPLACED,ACTIVE");
        // The client sees the new date and the reason, also the Root User.
        for (Browser client : List.of(root, boss)) {
            client.get("/tickets/" + ticketNo).andExpect(jsonPath("$.dueAt").value("2027-01-03T11:00:00Z")).andExpect(jsonPath("$.dueAtChangeReason").value("The part comes later"));
        }
        boss.get("/tickets/" + ticketNo + "/history").andExpect(jsonPath("$.items[0].message").value("Moved the deadline to Sun, 3 Jan, 5:00 pm. Reason: The part comes later"));
        // When it was late already, that stays in the reports.
        clock.set(Instant.parse("2027-01-04T04:00:00Z"));
        act(logIn(pm), ticketNo, "change-deadline", "\"dueAt\":\"2027-01-05T11:00:00Z\",\"reason\":\"More tests\"").andExpect(status().isOk());
        assertThat(deadlines(ticketNo)).isEqualTo("REPLACED,MISSED,ACTIVE");
    }

    @Test
    void anotherDeveloperCanTakeOver() throws Exception {
        String ticketNo = planned(developer);
        work(rakib, ticketNo, "WORKING", "").andExpect(status().isOk());
        act(arif, ticketNo, "change-assignees", ids(developer)).andExpect(status().is(422));
        act(arif, ticketNo, "change-assignees", ids(second)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PLANNED"));
        rakib.get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        logIn(second).get("/tickets/" + ticketNo).andExpect(status().isOk());
        assertThat(titles(developer)).contains("You do not have to work on this any more: " + ticketNo);
        // The status changed, so the others are told, as after a step of a developer.
        assertThat(titles(supervisor)).endsWith("In Progress: " + ticketNo, "Planned: " + ticketNo);
        // The client reads that something changed, never who.
        boss.get("/tickets/" + ticketNo + "/history").andExpect(jsonPath("$.items[0].message").value("Changed the developer"));
        // Back again: the same person a second time.
        act(arif, ticketNo, "change-assignees", ids(developer, second)).andExpect(status().isOk()).andExpect(jsonPath("$.assignees", hasSize(2)));
    }

    @Test
    void thePmSendsItBackAndNothingStays() throws Exception {
        String ticketNo = planned(developer);
        work(rakib, ticketNo, "PENDING", ",\"pendingReason\":\"WAITING_ACCESS\",\"note\":\"No key\"").andExpect(status().isOk());
        act(arif, ticketNo, "pm-send-back", "\"note\":\"This is for the card team\"").andExpect(status().isOk());
        arif.get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        rakib.get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        sadia.get("/tickets/" + ticketNo).andExpect(jsonPath("$.status").value("WITH_DATASOFT")).andExpect(jsonPath("$.dueAt").isEmpty()).andExpect(jsonPath("$.pmName").isEmpty())
                .andExpect(jsonPath("$.holdReason").isEmpty()).andExpect(content().string(containsString("This is for the card team")));
        boss.get("/tickets/" + ticketNo + "/history").andExpect(content().string(org.hamcrest.Matchers.not(containsString("card team"))));
        assertThat(deadlines(ticketNo)).isEqualTo("CANCELLED");
        assertThat(sadia.read(sadia.get("/tickets/" + ticketNo)).path("availableActions").toString()).contains("ROUTE_TO_PM");
    }

    // ---- work (UC15, UC17)

    @Test
    void theStatusFollowsAllDevelopers() throws Exception {
        String ticketNo = planned(developer, second);
        Browser mehedi = logIn(second);
        work(rakib, ticketNo, "TODO", "").andExpect(status().is(422));
        work(rakib, ticketNo, "PENDING", ",\"note\":\"x\"").andExpect(status().is(422));
        work(rakib, ticketNo, "PENDING", ",\"pendingReason\":\"OTHER\"").andExpect(status().is(422));
        work(rakib, ticketNo, "DONE", "").andExpect(status().is(422));
        work(rakib, ticketNo, "PENDING", ",\"pendingReason\":\"WAITING_RELEASE\",\"note\":\"n\"").andExpect(jsonPath("$.status").value("ON_HOLD")).andExpect(jsonPath("$.holdReason").value("WAITING_RELEASE"));
        work(mehedi, ticketNo, "WORKING", "").andExpect(jsonPath("$.status").value("IN_PROGRESS")).andExpect(jsonPath("$.holdReason").isEmpty());
        work(mehedi, ticketNo, "WORKING", "").andExpect(status().is(422));
        work(mehedi, ticketNo, "DONE", ",\"note\":\"New index\"").andExpect(jsonPath("$.status").value("ON_HOLD"));
        assertThat(column(ticketNo, "pm_check_pending")).isEqualTo("0");
        work(rakib, ticketNo, "DONE", ",\"note\":\"New screen\"").andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        assertThat(column(ticketNo, "pm_check_pending")).isEqualTo("1");
        assertThat(titles(supervisor)).contains("In Progress: " + ticketNo, "On Hold: " + ticketNo);
        assertThat(titles(reporter)).contains("Work has started: " + ticketNo);
    }

    @Test
    void thePrivateNoteIsOnlyForThePm() throws Exception {
        String ticketNo = planned(developer, second);
        String secret = "The key of Karim is lost";
        work(rakib, ticketNo, "PENDING", ",\"pendingReason\":\"WAITING_ACCESS\",\"note\":\"" + secret + "\"").andExpect(status().isOk());
        for (Browser may : List.of(arif, rakib, logIn(person(Role.OVERALL_ADMIN, null)))) {
            may.get("/tickets/" + ticketNo).andExpect(content().string(containsString(secret)));
        }
        arif.get("/tickets/" + ticketNo + "/history").andExpect(content().string(containsString(secret)));
        for (Browser other : List.of(root, boss, logIn(clientAdmin), sadia, kamrul, logIn(second))) {
            for (String part : List.of("", "/history", "/tracking", "/choices")) {
                String text = other.get("/tickets/" + ticketNo + part).andReturn().getResponse().getContentAsString();
                assertThat(text).doesNotContain(secret).doesNotContain("Karim");
            }
            // The reason is for everyone.
            other.get("/tickets/" + ticketNo).andExpect(jsonPath("$.holdReason").value("WAITING_ACCESS"));
        }
        assertThat(jdbc.sql("SELECT COUNT(*) FROM notification WHERE title LIKE '%Karim%' OR body LIKE '%Karim%'").query(Integer.class).single()).isZero();
    }

    @Test
    void theBoardShowsTheOwnWork() throws Exception {
        String todo = planned(developer);
        String waiting = planned(developer, second);
        String done = planned(developer);
        planned(second);
        work(rakib, waiting, "PENDING", ",\"pendingReason\":\"NEEDS_MORE_TESTING\",\"note\":\"n\"");
        work(rakib, done, "DONE", ",\"note\":\"n\"");
        JsonNode board = rakib.read(rakib.get("/my-work").andExpect(status().isOk()));
        assertThat(board.path("todo")).hasSize(1);
        assertThat(board.path("todo").path(0).path("ticket").path("ticketNo").asString()).isEqualTo(todo);
        assertThat(board.path("working")).hasSize(1);
        assertThat(board.path("working").path(0).path("pendingReason").asString()).isEqualTo("NEEDS_MORE_TESTING");
        assertThat(board.path("done").path("total").asInt()).isEqualTo(1);
        assertThat(board.path("done").path("items").path(0).path("ticket").path("ticketNo").asString()).isEqualTo(done);
        for (Browser other : List.of(root, boss, sadia, arif, kamrul, logIn(person(Role.OVERALL_ADMIN, null)))) {
            other.get("/my-work").andExpect(status().isForbidden());
        }
    }

    @Test
    void aStuckDeveloperTellsThePm() throws Exception {
        String ticketNo = planned(developer);
        act(rakib, ticketNo, "ask-pm-for-help", "\"text\":\" \"").andExpect(status().isBadRequest());
        act(rakib, ticketNo, "ask-pm-for-help", "\"text\":\"I do not have the test phone\"").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PLANNED"));
        assertThat(jdbc.sql("SELECT CONCAT(channel, ':', body) FROM chat_message m JOIN ticket t ON t.id = m.ticket_id WHERE t.ticket_no = ? AND m.sender_id = ?")
                .params(ticketNo, developer.getId()).query(String.class).single()).isEqualTo("PM_DEVELOPER:I do not have the test phone");
        assertThat(titles(pm)).last().asString().endsWith("needs help: " + ticketNo);
        arif.get("/tickets/" + ticketNo + "/history").andExpect(content().string(containsString("test phone")));
        sadia.get("/tickets/" + ticketNo + "/history").andExpect(content().string(org.hamcrest.Matchers.not(containsString("help"))));
    }

    @Test
    void thePmChecksTheFix() throws Exception {
        String ticketNo = planned(developer, second);
        act(arif, ticketNo, "approve-fix", "\"publicNote\":\"x\"").andExpect(status().isConflict());
        Browser mehedi = logIn(second);
        work(rakib, ticketNo, "DONE", ",\"note\":\"New server\"");
        act(arif, ticketNo, "approve-fix", "\"publicNote\":\"x\"").andExpect(status().isConflict());
        work(mehedi, ticketNo, "DONE", ",\"note\":\"New texts\"");
        act(arif, ticketNo, "reject-fix", "\"note\":\"Again\"," + ids(analyzer)).andExpect(status().is(422));
        act(arif, ticketNo, "reject-fix", "\"note\":\"Two messages still come\"," + ids(developer)).andExpect(status().isOk()).andExpect(jsonPath("$.pmCheckPending").value(false));
        rakib.get("/tickets/" + ticketNo).andExpect(jsonPath("$.myWorkStatus").value("WORKING")).andExpect(content().string(containsString("Two messages still come")));
        mehedi.get("/tickets/" + ticketNo).andExpect(jsonPath("$.myWorkStatus").value("DONE"));
        work(rakib, ticketNo, "DONE", ",\"note\":\"Now one\"");
        clock.forward(Duration.ofHours(1));
        act(arif, ticketNo, "approve-fix", "\"publicNote\":\"Every SMS comes once\"").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SOLVED"));
        root.get("/tickets/" + ticketNo).andExpect(jsonPath("$.solutionNote").value("Every SMS comes once")).andExpect(jsonPath("$.autoCloseAt").isNotEmpty());
        assertThat(deadlines(ticketNo)).isEqualTo("MET");
        assertThat(titles(reporter)).contains("Please check the fix: " + ticketNo);
        assertThat(column(ticketNo, "CONCAT(pm_check_pending, close_remind_at IS NOT NULL)")).isEqualTo("01");
        // The board keeps it under Done.
        rakib.get("/my-work").andExpect(jsonPath("$.done.total").value(1));
    }

    @Test
    void aBackupDeveloperWorksForTheColleague() throws Exception {
        String ticketNo = planned(developer);
        jdbc.sql("UPDATE app_user SET backup_user_id = ? WHERE id = ?").params(second.getId(), developer.getId()).update();
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, '2026-12-30', '2026-12-31')").param(developer.getId()).update();
        Browser mehedi = logIn(second);
        mehedi.get("/my-work").andExpect(jsonPath("$.todo", hasSize(1)));
        work(mehedi, ticketNo, "WORKING", "").andExpect(status().isOk());
        arif.get("/tickets/" + ticketNo).andExpect(jsonPath("$.assignees[0].developerId").value(developer.getId())).andExpect(jsonPath("$.assignees[0].workStatus").value("WORKING"));
        // The PM reads the name in "With now". The Analyzer does not.
        arif.get("/tickets/" + ticketNo).andExpect(jsonPath("$.withNow").value(developer.getFullName()));
        sadia.get("/tickets/" + ticketNo).andExpect(jsonPath("$.withNow").value("Development team"));
        arif.get("/tickets/" + ticketNo + "/history").andExpect(jsonPath("$.items[0].actorName").value(second.getFullName()));
    }

    /** The backup has own work on the same ticket. Both must be possible, or the ticket is never done. */
    @Test
    void aBackupWithOwnWorkOnTheTicketChoosesWhichWork() throws Exception {
        String ticketNo = planned(developer, second);
        work(rakib, ticketNo, "PENDING", ",\"pendingReason\":\"OTHER\",\"note\":\"n\"").andExpect(status().isOk());
        jdbc.sql("UPDATE app_user SET backup_user_id = ? WHERE id = ?").params(second.getId(), developer.getId()).update();
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, '2026-12-30', '2026-12-31')").param(developer.getId()).update();
        Browser mehedi = logIn(second);
        mehedi.get("/tickets/" + ticketNo).andExpect(jsonPath("$.myWorkStatus").value("TODO")).andExpect(jsonPath("$.myWorks", hasSize(2)))
                .andExpect(jsonPath("$.myWorks[0].forColleague").value(false)).andExpect(jsonPath("$.myWorks[1].workStatus").value("PENDING"))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString(developer.getFullName()))));
        mehedi.get("/my-work").andExpect(jsonPath("$.todo[0].forColleague").value(false)).andExpect(jsonPath("$.working[0].forColleague").value(true));
        work(mehedi, ticketNo, "DONE", ",\"note\":\"mine\"").andExpect(jsonPath("$.myWorkStatus").value("DONE"));
        work(mehedi, ticketNo, "DONE", ",\"note\":\"for the colleague\",\"workId\":" + workOf(ticketNo, developer)).andExpect(jsonPath("$.myWorks[1].workStatus").value("DONE"));
        assertThat(column(ticketNo, "pm_check_pending")).isEqualTo("1");
    }

    @Test
    void aFixGoesBackOnlyToSomeoneWhoCanWork() throws Exception {
        String ticketNo = planned(developer, second);
        work(rakib, ticketNo, "DONE", ",\"note\":\"n\"");
        work(logIn(second), ticketNo, "DONE", ",\"note\":\"n\"");
        kamrul.post("/users/" + developer.getId() + "/deactivate", "{}").andExpect(status().isNoContent());
        act(arif, ticketNo, "reject-fix", "\"note\":\"Again\"," + ids(developer)).andExpect(status().is(422)).andExpect(jsonPath("$.detail").value(containsString("turned off")));
        act(arif, ticketNo, "reject-fix", "\"note\":\"Again\"," + ids(second)).andExpect(status().isOk());
    }

    /** The role can change later. The old note must stay without a name. */
    @Test
    void anOldNoteOfADeveloperStaysWithoutAName() throws Exception {
        String ticketNo = planned(developer);
        rakib.post("/tickets/" + ticketNo + "/notes", "{\"expectedVersion\":" + version(ticketNo) + ",\"visibility\":\"DATASOFT\",\"text\":\"Seen before\"}").andExpect(status().isOk());
        jdbc.sql("UPDATE app_user SET role = 'ISSUE_ANALYZER' WHERE id = ?").param(developer.getId()).update();
        sadia.get("/tickets/" + ticketNo).andExpect(content().string(containsString("Seen before")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString(developer.getFullName()))));
    }

    @Test
    void whenADeveloperIsTurnedOffThePmIsTold() throws Exception {
        String ticketNo = planned(developer);
        kamrul.post("/users/" + developer.getId() + "/deactivate", "{}").andExpect(status().isNoContent());
        assertThat(titles(pm)).contains("Please choose another developer: " + ticketNo);
        act(arif, ticketNo, "change-assignees", ids(developer, second)).andExpect(status().is(422));
        act(arif, ticketNo, "change-assignees", ids(second)).andExpect(status().isOk());
    }

    // ---- without coding (UC16)

    @Test
    void theDatasoftAdministratorHandlesAGeneralRequest() throws Exception {
        String ticketNo = general();
        assertThat(column(ticketNo, "due_at")).isNotNull();
        Browser colleague = logIn(person(Role.DATASOFT_ADMIN, null));
        act(colleague, ticketNo, "start-general", "").andExpect(status().isForbidden());
        act(kamrul, ticketNo, "hold-general", "\"reason\":\"OTHER\"").andExpect(status().isConflict());
        act(kamrul, ticketNo, "start-general", "").andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        act(kamrul, ticketNo, "hold-general", "\"reason\":\"WAITING_THIRD_PARTY\"").andExpect(jsonPath("$.status").value("ON_HOLD")).andExpect(jsonPath("$.holdReason").value("WAITING_THIRD_PARTY"));
        root.get("/tickets/" + ticketNo).andExpect(jsonPath("$.holdReason").value("WAITING_THIRD_PARTY"));
        act(kamrul, ticketNo, "change-deadline", "\"dueAt\":\"2027-01-05T09:00:00Z\",\"reason\":\"The bank is closed\"").andExpect(status().isOk());
        act(kamrul, ticketNo, "start-general", "").andExpect(jsonPath("$.holdReason").isEmpty());
        kamrul.get("/tickets?general=true").andExpect(content().string(containsString(ticketNo)));
        act(kamrul, ticketNo, "solve-general", "\"publicNote\":\"The access is open again\"").andExpect(jsonPath("$.status").value("SOLVED"));
        assertThat(titles(supervisor)).contains("Solved: " + ticketNo);
        assertThat(deadlines(ticketNo)).isEqualTo("REPLACED,MET");
    }

    @Test
    void aGeneralRequestThatNeedsCodingGoesBack() throws Exception {
        String ticketNo = general();
        act(kamrul, ticketNo, "general-needs-coding", "\"note\":\"A bug in the page\"").andExpect(jsonPath("$.status").value("WITH_DATASOFT")).andExpect(jsonPath("$.route").value("DATASOFT_DEV"));
        assertThat(deadlines(ticketNo)).isEqualTo("CANCELLED");
        assertThat(titles(analyzer)).contains("Needs coding: " + ticketNo);
        act(sadia, ticketNo, "route-to-pm", "\"teamId\":" + team + ",\"pmId\":" + pm.getId()).andExpect(status().isOk());
    }

    // ---- someone leaves, or a mistake

    @Test
    void anotherAnalyzerOrPmGetsTheTicket() throws Exception {
        String ticketNo = planned(developer);
        AppUser lamia = person(Role.ISSUE_ANALYZER, null);
        AppUser shihab = person(Role.PROJECT_MANAGER, null);
        act(kamrul, ticketNo, "reassign-analyzer", "\"analyzerId\":" + lamia.getId()).andExpect(status().is(422));
        act(kamrul, ticketNo, "reassign-pm", "\"pmId\":" + shihab.getId()).andExpect(status().is(422));
        jdbc.sql("INSERT INTO client_analyzer (client_id, analyzer_id, is_primary) VALUES (?, ?, FALSE)").params(client.getId(), lamia.getId()).update();
        jdbc.sql("INSERT INTO project_team (client_id, name, pm_id) VALUES (?, 'Second', ?)").params(client.getId(), shihab.getId()).update();
        kamrul.get("/tickets/" + ticketNo + "/choices").andExpect(jsonPath("$.newAnalyzers", hasSize(1))).andExpect(jsonPath("$.newPms", hasSize(1)));
        act(kamrul, ticketNo, "reassign-analyzer", "\"analyzerId\":" + lamia.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.analyzerName").value(lamia.getFullName()));
        act(kamrul, ticketNo, "reassign-pm", "\"pmId\":" + shihab.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.teamName").value("Second"));
        act(kamrul, ticketNo, "reassign-pm", "\"pmId\":" + shihab.getId()).andExpect(status().is(422));
        arif.get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        // The work goes on: the developer stays.
        logIn(shihab).get("/tickets/" + ticketNo).andExpect(jsonPath("$.assignees", hasSize(1)));
        rakib.get("/tickets/" + ticketNo).andExpect(status().isOk());
    }

    @Test
    void theOverallAdministratorCorrectsAMistake() throws Exception {
        Browser shamima = logIn(person(Role.OVERALL_ADMIN, null));
        String ticketNo = planned(developer);
        String reason = ",\"adminReason\":\"Wrong team\"";
        act(arif, ticketNo, "admin-set-status", "\"holder\":\"ISSUE_ANALYZER\"" + reason).andExpect(status().isForbidden());
        act(shamima, ticketNo, "admin-set-status", "\"holder\":\"ISSUE_ANALYZER\"").andExpect(status().isBadRequest());
        act(shamima, ticketNo, "admin-set-status", "\"holder\":\"ISSUE_ANALYZER\"" + reason).andExpect(jsonPath("$.status").value("WITH_DATASOFT")).andExpect(jsonPath("$.pmName").isEmpty())
                .andExpect(jsonPath("$.assignees", hasSize(0))).andExpect(jsonPath("$.dueAt").isEmpty());
        assertThat(deadlines(ticketNo)).isEqualTo("CANCELLED");
        act(shamima, ticketNo, "admin-set-status", "\"holder\":\"PROJECT_MANAGER\"" + reason).andExpect(jsonPath("$.pmName").value(pm.getFullName()));
        act(shamima, ticketNo, "admin-set-status", "\"holder\":\"DATASOFT_ADMIN\"" + reason).andExpect(jsonPath("$.status").value("PLANNED")).andExpect(jsonPath("$.route").value("DATASOFT_GENERAL"))
                .andExpect(jsonPath("$.dueAt").isNotEmpty());
        act(shamima, ticketNo, "admin-set-status", "\"holder\":\"CLIENT_SUPERVISOR\"" + reason).andExpect(jsonPath("$.status").value("IN_REVIEW")).andExpect(jsonPath("$.route").value("INTERNAL"))
                .andExpect(jsonPath("$.dueAt").isEmpty()).andExpect(jsonPath("$.generalAdminName").isEmpty());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ticket_event e JOIN ticket t ON t.id = e.ticket_id WHERE t.ticket_no = ? AND e.action = 'ADMIN_SET_STATUS' AND e.admin_override")
                .param(ticketNo).query(Integer.class).single()).isEqualTo(4);
        // The client does not read the reason or the name.
        boss.get("/tickets/" + ticketNo + "/history").andExpect(jsonPath("$.items[0].message").value("Moved the ticket to the Client Supervisor"))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Wrong team"))));
        // The supervisor can go on as usual.
        act(boss, ticketNo, "solve-myself", "\"priority\":\"HIGH\"").andExpect(status().isOk());
    }

    @Test
    void aTicketFromInsideCanBeMovedToDatasoftWithoutItsPrivateParts() throws Exception {
        Browser shamima = logIn(person(Role.OVERALL_ADMIN, null));
        String ticketNo = submit(root, "Printer");
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "solve-myself", "\"priority\":\"HIGH\"");
        act(boss, ticketNo, "solve-inside", "\"solutionNote\":\"Secret way\"").andExpect(jsonPath("$.status").value("SOLVED"));
        act(shamima, ticketNo, "admin-set-status", "\"holder\":\"ISSUE_ANALYZER\",\"adminReason\":\"It is ours\"").andExpect(status().isOk());
        assertThat(column(ticketNo, "CONCAT_WS('-', solved_at, auto_close_at, close_remind_at, internal_solver_id, solution_note, sent_to_datasoft_at IS NOT NULL)")).isEqualTo("1");
        sadia.get("/tickets/" + ticketNo).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.not(containsString("Secret"))));
        // Also not how far the client was.
        sadia.get("/tickets/" + ticketNo + "/history").andExpect(jsonPath("$.items[0].toStatus").value("WITH_DATASOFT")).andExpect(content().string(org.hamcrest.Matchers.not(containsString("SOLVED"))));
        boss.get("/tickets/" + ticketNo + "/history").andExpect(jsonPath("$.items[0].fromStatus").value("SOLVED"));
    }

    /** Moving it inside Datasoft must not look like a new ticket. */
    @Test
    void aMovedTicketKeepsItsAnalyzerAndTheDayItCame() throws Exception {
        Browser shamima = logIn(person(Role.OVERALL_ADMIN, null));
        String ticketNo = general();
        AppUser lamia = person(Role.ISSUE_ANALYZER, null);
        jdbc.sql("INSERT INTO client_analyzer (client_id, analyzer_id, is_primary) VALUES (?, ?, FALSE)").params(client.getId(), lamia.getId()).update();
        act(kamrul, ticketNo, "reassign-analyzer", "\"analyzerId\":" + lamia.getId()).andExpect(status().isOk());
        String came = column(ticketNo, "sent_to_datasoft_at");
        clock.forward(Duration.ofMinutes(20));
        act(shamima, ticketNo, "admin-set-status", "\"holder\":\"PROJECT_MANAGER\",\"adminReason\":\"x\"").andExpect(jsonPath("$.analyzerName").value(lamia.getFullName()));
        assertThat(column(ticketNo, "sent_to_datasoft_at")).isEqualTo(came);
        assertThat(titles(lamia)).last().isEqualTo("The administrator moved " + ticketNo);
        // An Analyzer who does not work for this client any more loses it, and both are told.
        jdbc.sql("DELETE FROM client_analyzer WHERE analyzer_id = ?").param(lamia.getId()).update();
        act(shamima, ticketNo, "admin-set-status", "\"holder\":\"ISSUE_ANALYZER\",\"adminReason\":\"x\"").andExpect(jsonPath("$.analyzerName").value(analyzer.getFullName()));
        assertThat(titles(lamia)).last().isEqualTo(ticketNo + " is passed to " + analyzer.getFullName());
        act(shamima, ticketNo, "admin-set-status", "\"holder\":\"CLIENT_SUPERVISOR\",\"adminReason\":\"x\"").andExpect(status().isOk());
        assertThat(titles(analyzer)).last().isEqualTo("The client solves it: " + ticketNo);
    }

    /** During a dispute it would decide without the other side (D9). */
    @Test
    void nobodyMovesATicketDuringADispute() throws Exception {
        Browser shamima = logIn(person(Role.OVERALL_ADMIN, null));
        String ticketNo = sent();
        act(sadia, ticketNo, "return", "\"reason\":\"Not ours\",\"fileIds\":[" + upload(sadia, "log.txt") + "]").andExpect(status().isOk());
        act(boss, ticketNo, "disagree", "\"reason\":\"It is\",\"stopsOurBusiness\":false,\"fileIds\":[" + upload(boss, "letter.txt") + "]").andExpect(status().isOk());
        act(shamima, ticketNo, "admin-set-status", "\"holder\":\"CLIENT_SUPERVISOR\",\"adminReason\":\"x\"").andExpect(status().isConflict());
    }

    /** The Overall Administrator can do the step of a developer, and says for whom. */
    @Test
    void theOverallAdministratorWorksForADeveloper() throws Exception {
        Browser shamima = logIn(person(Role.OVERALL_ADMIN, null));
        String ticketNo = planned(developer, second);
        work(shamima, ticketNo, "WORKING", ",\"adminReason\":\"By phone\"").andExpect(status().is(422));
        work(shamima, ticketNo, "WORKING", ",\"adminReason\":\"By phone\",\"workId\":" + workOf(ticketNo, second)).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        // A developer cannot speak for another one.
        work(rakib, ticketNo, "DONE", ",\"note\":\"n\",\"workId\":" + workOf(ticketNo, second)).andExpect(status().is(422));
        work(rakib, ticketNo, "DONE", ",\"note\":\"n\"").andExpect(status().isOk()).andExpect(jsonPath("$.myWorkStatus").value("DONE"));
        assertThat(jdbc.sql("SELECT work_status FROM ticket_assignment WHERE developer_id = ?").param(second.getId()).query(String.class).single()).isEqualTo("WORKING");
    }
}
