package com.datasoft.uir.ticket.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.ticket.TicketFlow;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** UC18, UC19 and the lines of "Done when" of phase 8. Starts on Wednesday, 30 December 2026, 10:00. All times are in Dhaka. */
class FinishTest extends TicketFlow {

    @Autowired
    ClosingJob job;

    private Browser root;
    private Browser boss;
    private Browser sadia;
    private Browser arif;

    @BeforeEach
    void company() throws Exception {
        newCompany();
        linkDatasoft();
        logInAgain();
    }

    /** After some days, the sessions are over. */
    private void logInAgain() throws Exception {
        root = logIn(reporter);
        boss = logIn(supervisor);
        sadia = logIn(analyzer);
        arif = logIn(pm);
    }

    private void moveTo(String time) throws Exception {
        clock.set(at(time));
        logInAgain();
    }

    private static Instant at(String time) {
        return LocalDateTime.parse(time).atZone(ZoneId.of("Asia/Dhaka")).toInstant();
    }

    private String solvedInside() throws Exception {
        String ticketNo = submit(root, "Printer");
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "assign-solver", "\"solverId\":" + solver.getId() + ",\"priority\":\"HIGH\"").andExpect(status().isOk());
        act(logIn(solver), ticketNo, "solve-inside", "\"solutionNote\":\"New cable\"").andExpect(status().isOk());
        return ticketNo;
    }

    private String sent() throws Exception {
        String ticketNo = submit(root, "SMS is late");
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "send-to-datasoft", "\"productId\":" + product.getId()).andExpect(status().isOk());
        return ticketNo;
    }

    private String solvedByDevelopers() throws Exception {
        String ticketNo = sent();
        act(sadia, ticketNo, "route-to-pm", "\"teamId\":" + team + ",\"pmId\":" + pm.getId()).andExpect(status().isOk());
        fix(ticketNo);
        return ticketNo;
    }

    private void fix(String ticketNo) throws Exception {
        act(arif, ticketNo, "plan", "\"priority\":\"HIGH\",\"developerIds\":[" + developer.getId() + "]").andExpect(status().isOk());
        act(logIn(developer), ticketNo, "set-work-status", "\"workStatus\":\"DONE\",\"note\":\"n\"").andExpect(status().isOk());
        act(arif, ticketNo, "approve-fix", "\"publicNote\":\"Fixed\"").andExpect(status().isOk());
    }

    private String solvedWithoutCoding() throws Exception {
        String ticketNo = sent();
        act(sadia, ticketNo, "route-to-general", "\"datasoftAdminId\":" + datasoftAdmin.getId()).andExpect(status().isOk());
        act(logIn(datasoftAdmin), ticketNo, "solve-general", "\"publicNote\":\"Open again\"").andExpect(status().isOk());
        return ticketNo;
    }

    private List<String> titles(AppUser user) {
        return jdbc.sql("SELECT title FROM notification WHERE user_id = ? ORDER BY id").param(user.getId()).query(String.class).list();
    }

    // ---- answer and close

    @Test
    void theClientTriesItAndTheSupervisorCloses() throws Exception {
        String ticketNo = solvedByDevelopers();
        act(boss, ticketNo, "feedback-works", "").andExpect(status().isForbidden());
        act(root, ticketNo, "feedback-works", "").andExpect(status().isOk()).andExpect(jsonPath("$.reporterFeedback").value("WORKS"));
        act(root, ticketNo, "feedback-works", "").andExpect(status().isConflict());
        assertThat(titles(supervisor)).last().asString().endsWith("says it works: " + ticketNo);
        act(root, ticketNo, "confirm-close", "").andExpect(status().isForbidden());
        act(boss, ticketNo, "confirm-close", "").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED")).andExpect(jsonPath("$.closeReason").value("CONFIRMED"));
        assertThat(titles(reporter)).last().isEqualTo("Closed: " + ticketNo + ". How was the help?");
        assertThat(titles(analyzer)).contains("Closed by the client: " + ticketNo);
        // The job has nothing to do any more.
        assertThat(column(ticketNo, "CONCAT_WS('-', close_remind_at, auto_close_at)")).isEmpty();
    }

    @Test
    void theSupervisorCanCloseWithoutAnAnswer() throws Exception {
        String ticketNo = solvedInside();
        act(boss, ticketNo, "confirm-close", "").andExpect(jsonPath("$.status").value("CLOSED"));
        // Work inside the office stays inside.
        assertThat(jdbc.sql("SELECT DISTINCT e.visibility FROM ticket_event e JOIN ticket t ON t.id = e.ticket_id WHERE t.ticket_no = ? AND e.action = 'CONFIRM_CLOSE'").param(ticketNo).query(String.class).single())
                .isEqualTo("CLIENT");
    }

    // ---- back to the side that solved it last (5.6)

    @Test
    void stillNotWorkingGoesBackToThePm() throws Exception {
        String ticketNo = solvedByDevelopers();
        act(root, ticketNo, "feedback-not-working", "\"reason\":\" \"").andExpect(status().isBadRequest());
        act(root, ticketNo, "feedback-not-working", "\"reason\":\"Two SMS again\"").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITH_DATASOFT")).andExpect(jsonPath("$.dueAt").isEmpty());
        for (AppUser user : List.of(pm, analyzer, supervisor)) {
            assertThat(titles(user)).last().isEqualTo("Still not working: " + ticketNo);
        }
        arif.get("/tickets/" + ticketNo).andExpect(jsonPath("$.pmName").value(pm.getFullName())).andExpect(jsonPath("$.assignees", hasSize(0)));
        arif.get("/tickets/" + ticketNo + "/history").andExpect(content().string(containsString("Two SMS again")));
        logIn(developer).get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        assertThat(column(ticketNo, "CONCAT_WS('-', solved_at, close_remind_at, auto_close_at, priority, reporter_feedback, reopen_count)")).isEqualTo("0");
        // The same developer can do it once more.
        fix(ticketNo);
        assertThat(column(ticketNo, "status")).isEqualTo("SOLVED");
    }

    @Test
    void stillNotWorkingInsideGoesBackToTheSupervisor() throws Exception {
        String ticketNo = solvedInside();
        act(boss, ticketNo, "feedback-not-working", "\"reason\":\"Paper stuck\"").andExpect(jsonPath("$.status").value("IN_REVIEW")).andExpect(jsonPath("$.internalSolverName").isEmpty());
        logIn(solver).get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        // Later at Datasoft, nobody reads about the first try.
        act(boss, ticketNo, "send-to-datasoft", "\"productId\":" + product.getId()).andExpect(status().isOk());
        for (String part : List.of("", "/history", "/tracking")) {
            sadia.get("/tickets/" + ticketNo + part).andExpect(status().isOk()).andExpect(content().string(not(containsString("Paper stuck")))).andExpect(content().string(not(containsString("New cable"))));
        }
    }

    @Test
    void aGeneralRequestGetsANewDeadline() throws Exception {
        String ticketNo = solvedWithoutCoding();
        act(root, ticketNo, "feedback-not-working", "\"reason\":\"No access\"").andExpect(jsonPath("$.status").value("PLANNED")).andExpect(jsonPath("$.dueAt").isNotEmpty());
        assertThat(titles(datasoftAdmin)).last().isEqualTo("Still not working: " + ticketNo);
        assertThat(jdbc.sql("SELECT GROUP_CONCAT(d.state ORDER BY d.cycle_no) FROM ticket_deadline d JOIN ticket t ON t.id = d.ticket_id WHERE t.ticket_no = ?").param(ticketNo).query(String.class).single())
                .isEqualTo("MET,ACTIVE");
    }

    /** Their account was turned off after the ticket was closed, so nobody took it over then. */
    @Test
    void aTicketNeverGoesBackToAnAccountThatIsTurnedOff() throws Exception {
        AppUser otherAdmin = person(Role.DATASOFT_ADMIN, null);
        AppUser otherAnalyzer = person(Role.ISSUE_ANALYZER, null);
        String general = solvedWithoutCoding();
        String coded = solvedByDevelopers();
        String withoutPm = solvedByDevelopers();
        String inside = solvedInside();
        for (String ticketNo : List.of(general, coded, withoutPm, inside)) {
            act(boss, ticketNo, "confirm-close", "").andExpect(status().isOk());
        }
        off(datasoftAdmin);
        // Other tests have active administrators too. This one must be a real choice, so nobody else is on duty.
        jdbc.sql("UPDATE app_user SET status = 'INVITED' WHERE role = 'DATASOFT_ADMIN' AND status = 'ACTIVE' AND id <> ?").param(otherAdmin.getId()).update();
        act(root, general, "reopen", "\"reason\":\"Again\"").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PLANNED"));
        assertThat(titles(otherAdmin)).contains("Reopened: " + general);

        off(pm);
        AppUser newPm = person(Role.PROJECT_MANAGER, null);
        jdbc.sql("UPDATE project_team SET pm_id = ? WHERE id = ?").params(newPm.getId(), team).update();
        act(root, coded, "reopen", "\"reason\":\"Again\"").andExpect(status().isOk());
        assertThat(titles(newPm)).contains("Reopened: " + coded);

        off(newPm);
        off(analyzer);
        jdbc.sql("UPDATE client_analyzer SET analyzer_id = ? WHERE client_id = ?").params(otherAnalyzer.getId(), client.getId()).update();
        act(root, withoutPm, "reopen", "\"reason\":\"Again\"").andExpect(status().isOk());
        assertThat(titles(otherAnalyzer)).contains("Please choose a PM: " + withoutPm);

        off(supervisor);
        act(root, inside, "reopen", "\"reason\":\"Again\"").andExpect(status().isOk());
        assertThat(titles(clientAdmin)).contains("Please choose a supervisor: " + inside);
    }

    private void off(AppUser user) {
        jdbc.sql("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?").param(user.getId()).update();
    }

    /** Both administrators decided that the client solves it. That counts more than who solved it last. */
    @Test
    void afterADecisionForTheClientItDoesNotGoBackToDatasoft() throws Exception {
        String ticketNo = solvedByDevelopers();
        jdbc.sql("INSERT INTO ticket_return (ticket_id, reason, returned_by, returned_at) SELECT id, 'R', ?, submitted_at FROM ticket WHERE ticket_no = ?").params(analyzer.getId(), ticketNo).update();
        jdbc.sql("""
                INSERT INTO ticket_dispute (ticket_id, return_id, stage, client_reason, opened_by, opened_at, final_owner, final_note, resolved_at)
                SELECT t.id, r.id, 'RESOLVED', 'C', ?, t.submitted_at, 'CLIENT', 'F', t.submitted_at FROM ticket t JOIN ticket_return r ON r.ticket_id = t.id WHERE t.ticket_no = ?""")
                .params(supervisor.getId(), ticketNo).update();
        act(root, ticketNo, "feedback-not-working", "\"reason\":\"Same\"").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW"));
        assertThat(column(ticketNo, "CONCAT_WS('-', route, pm_id, team_id)")).isEqualTo("INTERNAL");
        assertThat(titles(supervisor)).contains("Still not working: " + ticketNo);
    }

    // ---- automatic closing

    /** The server was off for days. Nobody was asked yet, so UIR does not close it at once. */
    @Test
    void afterALongStopTheClientIsAskedFirst() throws Exception {
        String ticketNo = solvedInside();
        clock.set(at("2027-01-06T11:00"));
        job.run();
        job.run();
        assertThat(column(ticketNo, "status")).isEqualTo("SOLVED");
        assertThat(titles(reporter)).contains("Does it work now? Please answer: " + ticketNo);
        clock.set(at("2027-01-07T11:00"));
        job.run();
        assertThat(column(ticketNo, "status")).isEqualTo("CLOSED");
    }

    @Test
    void aSolvedTicketClosesByItselfAfterThreeWorkingDays() throws Exception {
        String ticketNo = solvedByDevelopers();
        // Thursday, then the weekend, then Sunday is day 2 and Monday is day 3.
        clock.set(at("2027-01-03T09:59"));
        job.run();
        assertThat(titles(reporter)).noneMatch(title -> title.startsWith("Does it work now?"));
        clock.set(at("2027-01-03T10:00"));
        String before = column(ticketNo, "CONCAT(version, updated_at)");
        job.run();
        job.run();
        assertThat(titles(reporter)).filteredOn(title -> title.equals("Does it work now? Please answer: " + ticketNo)).hasSize(1);
        assertThat(titles(supervisor)).filteredOn(title -> title.equals("Please confirm and close: " + ticketNo)).hasSize(1);
        assertThat(column(ticketNo, "CONCAT(version, updated_at)")).isEqualTo(before);

        clock.set(at("2027-01-04T09:59"));
        job.run();
        assertThat(column(ticketNo, "status")).isEqualTo("SOLVED");
        clock.set(at("2027-01-04T10:00"));
        Work run = job::run;
        together(List.of(run, run, run));
        job.run();
        assertThat(column(ticketNo, "CONCAT_WS('-', status, close_reason)")).isEqualTo("CLOSED-AUTO");
        for (AppUser user : List.of(reporter, supervisor, analyzer)) {
            assertThat(titles(user)).filteredOn(title -> title.equals("Closed by UIR: " + ticketNo)).hasSize(1);
        }
        logIn(supervisor).get("/tickets/" + ticketNo + "/history").andExpect(jsonPath("$.items[0].actorName").value("UIR")).andExpect(jsonPath("$.items[0].toStatus").value("CLOSED"));
        // It can be opened again like every other closed ticket.
        act(logIn(reporter), ticketNo, "reopen", "\"reason\":\"I was away\"").andExpect(jsonPath("$.status").value("WITH_DATASOFT"));
    }

    @Test
    void stillNotWorkingStopsTheAutomaticClosing() throws Exception {
        String ticketNo = solvedInside();
        act(root, ticketNo, "feedback-not-working", "\"reason\":\"Same\"").andExpect(status().isOk());
        clock.set(at("2027-01-10T10:00"));
        job.run();
        assertThat(column(ticketNo, "status")).isEqualTo("IN_REVIEW");
    }

    /** Someone who said that it works is not asked again. */
    @Test
    void theReminderAsksOnlyWhoDidNotAnswer() throws Exception {
        String ticketNo = solvedInside();
        act(root, ticketNo, "feedback-works", "").andExpect(status().isOk());
        clock.set(at("2027-01-03T10:00"));
        job.run();
        assertThat(titles(reporter)).noneMatch(title -> title.startsWith("Does it work now?"));
        assertThat(titles(supervisor)).contains("Please confirm and close: " + ticketNo);
        assertThat(titles(analyzer)).isEmpty();
    }

    // ---- stars

    @Test
    void theRootUserGivesStarsOnce() throws Exception {
        String ticketNo = solvedByDevelopers();
        act(root, ticketNo, "rate", "\"stars\":4").andExpect(status().isConflict());
        act(boss, ticketNo, "confirm-close", "");
        act(root, ticketNo, "rate", "\"stars\":6").andExpect(status().isBadRequest());
        act(boss, ticketNo, "rate", "\"stars\":5").andExpect(status().isForbidden());
        act(root, ticketNo, "rate", "\"stars\":4,\"comment\":\"Fast\"").andExpect(status().isOk()).andExpect(jsonPath("$.rating.stars").value(4)).andExpect(jsonPath("$.rating.comment").value("Fast"));
        act(root, ticketNo, "rate", "\"stars\":1").andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("This ticket has its stars already."));
        arif.get("/tickets/" + ticketNo).andExpect(jsonPath("$.rating.stars").value(4));
    }

    /** The stars are about the work inside the office. Datasoft must not read them when the ticket comes later (4.4). */
    @Test
    void starsForInsideWorkStayInside() throws Exception {
        String ticketNo = solvedInside();
        act(boss, ticketNo, "confirm-close", "");
        act(root, ticketNo, "rate", "\"stars\":2,\"comment\":\"Imran came late\"").andExpect(status().isOk());
        act(root, ticketNo, "reopen", "\"reason\":\"Again\"");
        clock.forward(java.time.Duration.ofMinutes(5));
        act(boss, ticketNo, "send-to-datasoft", "\"productId\":" + product.getId()).andExpect(status().isOk());
        act(sadia, ticketNo, "route-to-pm", "\"teamId\":" + team + ",\"pmId\":" + pm.getId()).andExpect(status().isOk());
        act(arif, ticketNo, "plan", "\"priority\":\"HIGH\",\"developerIds\":[" + developer.getId() + "]").andExpect(status().isOk());
        for (Browser datasoft : List.of(sadia, arif, logIn(developer), logIn(datasoftAdmin))) {
            for (String part : List.of("", "/history", "/tracking")) {
                // A developer has no right to read the full history, and gets 403 there.
                datasoft.get("/tickets/" + ticketNo + part).andExpect(content().string(not(containsString("Imran came late"))));
            }
            datasoft.get("/tickets/" + ticketNo).andExpect(status().isOk()).andExpect(jsonPath("$.rating").isEmpty());
        }
        boss.get("/tickets/" + ticketNo).andExpect(jsonPath("$.rating.stars").value(2));
    }

    @Test
    void aRejectedTicketGetsNoStarsButCanBeOpenedAgain() throws Exception {
        String ticketNo = submit(root, "Colour");
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "reject", "\"reason\":\"No problem\"").andExpect(status().isOk());
        act(root, ticketNo, "rate", "\"stars\":4").andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("A rejected ticket gets no stars."));
        act(root, ticketNo, "reopen", "\"reason\":\"It is one\"").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW")).andExpect(jsonPath("$.closeReason").isEmpty());
    }

    // ---- open again

    @Test
    void reopenWorksOnDaySevenAndNotLater() throws Exception {
        String first = solvedInside();
        String second = solvedInside();
        act(boss, first, "confirm-close", "");
        act(boss, second, "confirm-close", "");
        root.get("/tickets/" + first + "/choices").andExpect(jsonPath("$.reopenDaysLeft").value(7));
        moveTo("2027-01-06T23:50");
        root.get("/tickets/" + first + "/choices").andExpect(jsonPath("$.reopenDaysLeft").value(0));
        act(root, first, "reopen", "\"reason\":\"Again\"").andExpect(status().isOk());
        moveTo("2027-01-07T00:10");
        act(boss, second, "reopen", "\"reason\":\"Again\"").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REOPEN_WINDOW_PASSED"));
        root.get("/tickets/" + second + "/choices").andExpect(jsonPath("$.reopenDaysLeft").isEmpty());
        assertThat(root.read(root.get("/tickets/" + second)).path("availableActions").toString()).doesNotContain("REOPEN").contains("RATE");
        // Then a new ticket is linked with the old one.
        String next = root.read(root.post("/tickets", newTicketBody("Again", ",\"linkedTicketNo\":\"" + second + "\""))).path("ticketNo").asString();
        root.get("/tickets/" + next).andExpect(jsonPath("$.linkedTicketNo").value(second));
    }

    @Test
    void theThirdReopenAlertsThePmAndBothAdministrators() throws Exception {
        String ticketNo = solvedByDevelopers();
        String alert = "Reopened more than 2 times: " + ticketNo;
        for (int time = 1; time <= 3; time++) {
            act(boss, ticketNo, "confirm-close", "").andExpect(status().isOk());
            for (AppUser user : List.of(pm, clientAdmin, datasoftAdmin)) {
                assertThat(titles(user)).as("before number " + time).doesNotContain(alert);
            }
            act(root, ticketNo, "reopen", "\"reason\":\"Again\"").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITH_DATASOFT"));
            assertThat(titles(pm)).contains("Reopened: " + ticketNo);
            if (time < 3) {
                fix(ticketNo);
            }
        }
        for (AppUser user : List.of(pm, clientAdmin, datasoftAdmin)) {
            assertThat(titles(user)).filteredOn(alert::equals).hasSize(1);
        }
        assertThat(column(ticketNo, "reopen_count")).isEqualTo("3");
    }

    /** Datasoft never heard of this ticket, and must not hear of it now (4.2, rule 4). */
    @Test
    void theAlertOfAnInsideTicketStaysInside() throws Exception {
        String ticketNo = solvedInside();
        jdbc.sql("UPDATE ticket SET reopen_count = 2 WHERE ticket_no = ?").param(ticketNo).update();
        act(boss, ticketNo, "confirm-close", "");
        act(boss, ticketNo, "reopen", "\"reason\":\"Again\"").andExpect(status().isOk());
        assertThat(titles(clientAdmin)).contains("Reopened more than 2 times: " + ticketNo);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM notification n JOIN app_user u ON u.id = n.user_id JOIN ticket t ON t.id = n.ticket_id WHERE t.ticket_no = ? AND u.client_id IS NULL")
                .param(ticketNo).query(Integer.class).single()).isZero();
        // The reporter hears that the supervisor opened it again.
        assertThat(titles(reporter)).last().isEqualTo("Reopened: " + ticketNo);
    }

    @Test
    void anotherRootUserCannotAnswer() throws Exception {
        String ticketNo = solvedInside();
        Browser colleague = logIn(person(Role.ROOT_USER, client));
        for (String action : List.of("feedback-works", "feedback-not-working", "reopen", "rate")) {
            act(colleague, ticketNo, action, "\"reason\":\"x\",\"stars\":1").andExpect(status().isNotFound());
        }
    }
}
