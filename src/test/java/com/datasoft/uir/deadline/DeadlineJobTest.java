package com.datasoft.uir.deadline;

import static org.assertj.core.api.Assertions.assertThat;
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

/** The lines of "Done when" of phase 7. The test starts on Wednesday, 30 December 2026, 10:00. HIGH ends on Thursday at 10:00. All times are in Dhaka. */
class DeadlineJobTest extends TicketFlow {

    private static final String HALF = "Half of the time is used: ";
    private static final String MOST = "Three quarters of the time is used: ";
    private static final String MISSED = "Deadline missed: ";
    private static final String STILL = "Still late: ";

    @Autowired
    DeadlineJob job;

    private Browser root;
    private Browser boss;
    private AppUser overall;

    @BeforeEach
    void company() throws Exception {
        newCompany();
        linkDatasoft();
        overall = person(Role.OVERALL_ADMIN, null);
        root = logIn(reporter);
        boss = logIn(supervisor);
    }

    private String sent() throws Exception {
        String ticketNo = submit(root, "SMS is late");
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "send-to-datasoft", "\"productId\":" + product.getId()).andExpect(status().isOk());
        return ticketNo;
    }

    private String planned() throws Exception {
        String ticketNo = sent();
        act(logIn(analyzer), ticketNo, "route-to-pm", "\"teamId\":" + team + ",\"pmId\":" + pm.getId()).andExpect(status().isOk());
        act(logIn(pm), ticketNo, "plan", "\"priority\":\"HIGH\",\"developerIds\":[" + developer.getId() + "]").andExpect(jsonPath("$.dueAt").value("2026-12-31T04:00:00Z"));
        return ticketNo;
    }

    private void runAt(String time) {
        clock.set(at(time));
        job.run();
    }

    private static Instant at(String time) {
        return LocalDateTime.parse(time).atZone(ZoneId.of("Asia/Dhaka")).toInstant();
    }

    /** How many notifications with this title the person has. */
    private int told(AppUser user, String title) {
        return jdbc.sql("SELECT COUNT(*) FROM notification WHERE user_id = ? AND title = ?").params(user.getId(), title).query(Integer.class).single();
    }

    private int toldDeadlines(AppUser user, String ticketNo) {
        // Administrators also hear about the tickets of other tests.
        return jdbc.sql("SELECT COUNT(*) FROM notification WHERE user_id = ? AND title LIKE ? AND type IN ('DEADLINE_NEAR', 'DEADLINE_MISSED')").params(user.getId(), "%" + ticketNo).query(Integer.class).single();
    }

    @Test
    void eachReminderComesOnceAtTheRightTime() throws Exception {
        String ticketNo = planned();
        runAt("2026-12-30T14:29");
        assertThat(toldDeadlines(developer, ticketNo)).isZero();

        runAt("2026-12-30T14:30");
        job.run();
        assertThat(told(developer, HALF + ticketNo)).isEqualTo(1);
        assertThat(toldDeadlines(pm, ticketNo)).isZero();

        runAt("2026-12-30T16:44");
        assertThat(toldDeadlines(developer, ticketNo)).isEqualTo(1);
        runAt("2026-12-30T16:45");
        job.run();
        assertThat(told(developer, MOST + ticketNo)).isEqualTo(1);
        assertThat(told(pm, MOST + ticketNo)).isEqualTo(1);
        assertThat(toldDeadlines(supervisor, ticketNo)).isZero();

        // Exactly on time is not late.
        runAt("2026-12-31T10:00");
        assertThat(toldDeadlines(analyzer, ticketNo)).isZero();
        runAt("2026-12-31T10:01");
        job.run();
        for (AppUser user : List.of(developer, pm, analyzer, datasoftAdmin, supervisor)) {
            assertThat(told(user, MISSED + ticketNo)).as(user.getRole().name()).isEqualTo(1);
        }
        for (AppUser user : List.of(reporter, clientAdmin, overall, solver)) {
            assertThat(toldDeadlines(user, ticketNo)).as(user.getRole().name()).isZero();
        }
        assertThat(jdbc.sql("SELECT body FROM notification WHERE user_id = ? AND title = ?").params(pm.getId(), MISSED + ticketNo).query(String.class).single())
                .isEqualTo("Write the reason and give a new date.");
        assertThat(jdbc.sql("SELECT level FROM notification WHERE user_id = ? AND title = ?").params(supervisor.getId(), MISSED + ticketNo).query(String.class).single()).isEqualTo("CRITICAL");
    }

    @Test
    void twoJobsAtTheSameMomentSendNothingTwice() throws Exception {
        String first = planned();
        String second = planned();
        clock.set(at("2026-12-31T10:01"));
        Work run = job::run;
        together(List.of(run, run, run, run));
        // A run leaves a ticket that another one has. The next one takes what is left.
        job.run();
        for (String ticketNo : List.of(first, second)) {
            assertThat(told(pm, MISSED + ticketNo)).isEqualTo(1);
            assertThat(told(supervisor, MISSED + ticketNo)).isEqualTo(1);
        }
    }

    /** The server was down: the old reminders are not interesting any more. */
    @Test
    void onlyTheNewestReminderIsSent() throws Exception {
        String ticketNo = planned();
        runAt("2026-12-30T17:00");
        assertThat(told(developer, MOST + ticketNo)).isEqualTo(1);
        assertThat(told(developer, HALF + ticketNo)).isZero();
        runAt("2026-12-31T11:00");
        job.run();
        assertThat(toldDeadlines(developer, ticketNo)).isEqualTo(2);
    }

    @Test
    void nothingIsSentWhileTheClockIsStopped() throws Exception {
        String ticketNo = planned();
        clock.set(at("2026-12-30T14:00"));
        act(logIn(analyzer), ticketNo, "ask-client", "\"question\":\"Which numbers?\"").andExpect(status().isOk());
        runAt("2027-01-03T12:00");
        assertThat(toldDeadlines(developer, ticketNo) + toldDeadlines(pm, ticketNo) + toldDeadlines(supervisor, ticketNo)).isZero();
        act(logIn(supervisor), ticketNo, "answer-client", "\"answer\":\"All\"").andExpect(status().isOk());
        job.run();
        assertThat(toldDeadlines(developer, ticketNo)).isZero();
        // 30 working minutes were left until the first half was over.
        runAt("2027-01-03T12:30");
        assertThat(told(developer, HALF + ticketNo)).isEqualTo(1);
    }

    @Test
    void aLateTicketInsideStaysInside() throws Exception {
        String ticketNo = submit(root, "Printer");
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "assign-solver", "\"solverId\":" + solver.getId() + ",\"priority\":\"HIGH\"").andExpect(status().isOk());
        runAt("2026-12-30T14:30");
        assertThat(told(solver, HALF + ticketNo)).isEqualTo(1);
        assertThat(toldDeadlines(supervisor, ticketNo)).isZero();
        runAt("2026-12-30T16:45");
        assertThat(told(supervisor, MOST + ticketNo)).isEqualTo(1);
        assertThat(toldDeadlines(clientAdmin, ticketNo)).isZero();
        runAt("2026-12-31T10:01");
        runAt("2026-12-31T14:00");
        for (AppUser user : List.of(solver, supervisor, clientAdmin)) {
            assertThat(told(user, MISSED + ticketNo)).isEqualTo(1);
            assertThat(told(user, STILL + ticketNo)).isEqualTo(1);
        }
        assertThat(jdbc.sql("SELECT COUNT(*) FROM notification n JOIN app_user u ON u.id = n.user_id JOIN ticket t ON t.id = n.ticket_id WHERE t.ticket_no = ? AND u.client_id IS NULL")
                .param(ticketNo).query(Integer.class).single()).isZero();
    }

    /** The supervisor who solves it alone is in the list two times, but gets one message. */
    @Test
    void nobodyGetsTheSameMessageTwice() throws Exception {
        String ticketNo = submit(root, "Printer");
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "solve-myself", "\"priority\":\"HIGH\"").andExpect(status().isOk());
        jdbc.sql("UPDATE app_user SET backup_user_id = ? WHERE id = ?").params(clientAdmin.getId(), supervisor.getId()).update();
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, '2026-12-30', '2026-12-31')").param(supervisor.getId()).update();
        runAt("2026-12-31T10:01");
        assertThat(told(supervisor, MISSED + ticketNo)).isEqualTo(1);
        assertThat(told(clientAdmin, MISSED + ticketNo)).isEqualTo(1);
    }

    @Test
    void aSecondMissedDeadlineGoesToBothAdministratorsAtOnce() throws Exception {
        String ticketNo = planned();
        runAt("2026-12-31T10:01");
        act(logIn(pm), ticketNo, "change-deadline", "\"dueAt\":\"" + at("2026-12-31T12:00") + "\",\"reason\":\"One more test\"").andExpect(status().isOk());
        // A new date before the second one is over changes nothing: the first one was missed.
        act(logIn(pm), ticketNo, "change-deadline", "\"dueAt\":\"" + at("2026-12-31T13:00") + "\",\"reason\":\"Slow server\"").andExpect(status().isOk());
        runAt("2026-12-31T12:30");
        assertThat(toldDeadlines(overall, ticketNo) + toldDeadlines(clientAdmin, ticketNo)).isZero();
        runAt("2026-12-31T13:01");
        job.run();
        runAt("2027-01-03T17:00");
        for (AppUser user : List.of(developer, pm, analyzer, datasoftAdmin, supervisor, overall, clientAdmin)) {
            assertThat(told(user, STILL + ticketNo)).as(user.getRole().name()).isEqualTo(1);
        }
        assertThat(told(pm, MISSED + ticketNo)).isEqualTo(1);
    }

    @Test
    void withoutANewDateItIsEscalatedAfterFourWorkingHours() throws Exception {
        String ticketNo = planned();
        runAt("2026-12-31T10:01");
        runAt("2026-12-31T13:59");
        assertThat(toldDeadlines(overall, ticketNo)).isZero();
        runAt("2026-12-31T14:00");
        job.run();
        assertThat(told(overall, STILL + ticketNo)).isEqualTo(1);
        assertThat(told(clientAdmin, STILL + ticketNo)).isEqualTo(1);
    }

    /** The server was down when it happened. Nobody knew it, so the four hours start now. */
    @Test
    void afterALongStopThePmStillGetsFourHours() throws Exception {
        String ticketNo = planned();
        runAt("2026-12-31T15:00");
        runAt("2026-12-31T15:01");
        assertThat(told(pm, MISSED + ticketNo)).isEqualTo(1);
        assertThat(toldDeadlines(overall, ticketNo)).isZero();
        runAt("2027-01-03T09:59");
        assertThat(toldDeadlines(overall, ticketNo)).isZero();
        runAt("2027-01-03T10:00");
        assertThat(told(overall, STILL + ticketNo)).isEqualTo(1);
    }

    /** The clock stopped after the deadline, but before the job saw it. */
    @Test
    void aStoppedClockDoesNotUseUpTheFourHours() throws Exception {
        String ticketNo = planned();
        clock.set(at("2026-12-31T10:00").plusSeconds(30));
        act(logIn(analyzer), ticketNo, "ask-client", "\"question\":\"Which numbers?\"").andExpect(status().isOk());
        runAt("2027-01-03T12:00");
        assertThat(toldDeadlines(pm, ticketNo)).isZero();
        act(logIn(supervisor), ticketNo, "answer-client", "\"answer\":\"All\"").andExpect(status().isOk());
        job.run();
        runAt("2027-01-03T12:05");
        assertThat(told(pm, MISSED + ticketNo)).isEqualTo(1);
        assertThat(toldDeadlines(overall, ticketNo)).isZero();
        runAt("2027-01-03T16:00");
        assertThat(told(overall, STILL + ticketNo)).isEqualTo(1);
    }

    @Test
    void theBackupOfWhoMustActReadsWhatToDo() throws Exception {
        String ticketNo = sent();
        AppUser backup = person(Role.DATASOFT_ADMIN, null);
        act(logIn(analyzer), ticketNo, "route-to-general", "\"datasoftAdminId\":" + datasoftAdmin.getId()).andExpect(status().isOk());
        jdbc.sql("UPDATE app_user SET backup_user_id = ? WHERE id = ?").params(backup.getId(), datasoftAdmin.getId()).update();
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, '2026-12-30', '2027-01-05')").param(datasoftAdmin.getId()).update();
        runAt("2026-12-31T10:01");
        assertThat(jdbc.sql("SELECT body FROM notification WHERE user_id = ? AND title = ?").params(backup.getId(), MISSED + ticketNo).query(String.class).single())
                .isEqualTo("Write the reason and give a new date.");
    }

    @Test
    void aNewDateInTimeStopsTheEscalation() throws Exception {
        String ticketNo = planned();
        runAt("2026-12-31T10:01");
        act(logIn(pm), ticketNo, "change-deadline", "\"dueAt\":\"" + at("2027-01-04T12:00") + "\",\"reason\":\"One more test\"").andExpect(status().isOk());
        runAt("2026-12-31T17:00");
        assertThat(toldDeadlines(overall, ticketNo)).isZero();
    }

    @Test
    void aGeneralRequestWarnsItsAdministrator() throws Exception {
        String ticketNo = sent();
        AppUser other = person(Role.DATASOFT_ADMIN, null);
        act(logIn(analyzer), ticketNo, "route-to-general", "\"datasoftAdminId\":" + datasoftAdmin.getId()).andExpect(status().isOk());
        runAt("2026-12-30T14:30");
        runAt("2026-12-30T16:45");
        assertThat(told(datasoftAdmin, HALF + ticketNo) + told(datasoftAdmin, MOST + ticketNo)).isEqualTo(2);
        assertThat(toldDeadlines(other, ticketNo)).isZero();
        runAt("2026-12-31T10:01");
        assertThat(told(other, MISSED + ticketNo)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT body FROM notification WHERE user_id = ? AND title = ?").params(datasoftAdmin.getId(), MISSED + ticketNo).query(String.class).single())
                .isEqualTo("Write the reason and give a new date.");
    }

    /** The list shows late tickets first, also when another one is more urgent (UC20). */
    @Test
    void lateTicketsAreOnTopOfTheList() throws Exception {
        String late = planned();
        String urgent = submit(root, "New");
        jdbc.sql("UPDATE ticket SET reported_urgency = 'CRITICAL' WHERE ticket_no = ?").param(urgent).update();
        boss.get("/tickets?sort=PRIORITY").andExpect(jsonPath("$.items[0].ticketNo").value(urgent));
        clock.set(at("2026-12-31T10:01"));
        logIn(supervisor).get("/tickets?sort=PRIORITY").andExpect(jsonPath("$.items[0].ticketNo").value(late)).andExpect(jsonPath("$.items[0].late").value(true))
                .andExpect(jsonPath("$.items[1].ticketNo").value(urgent)).andExpect(jsonPath("$.total").value(2));
    }
}
