package com.datasoft.uir.ticket.action;

import static org.assertj.core.api.Assertions.assertThat;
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

/** UC8: a reminder after 120 working minutes. All times are in Dhaka. */
class IdleReviewJobTest extends TicketFlow {

    @Autowired
    IdleReviewJob job;

    private Browser root;

    @BeforeEach
    void company() throws Exception {
        newCompany();
        root = logIn(reporter);
    }

    private void runAt(String time) {
        clock.set(at(time));
        job.run();
    }

    private static Instant at(String time) {
        return LocalDateTime.parse(time).atZone(ZoneId.of("Asia/Dhaka")).toInstant();
    }

    private int told(AppUser user) {
        return jdbc.sql("SELECT COUNT(*) FROM notification WHERE user_id = ? AND title LIKE 'Nobody has checked this yet: %'").param(user.getId()).query(Integer.class).single();
    }

    @Test
    void theSupervisorIsRemindedOnceForEachStep() throws Exception {
        String ticketNo = submit(root, "New");
        String before = column(ticketNo, "CONCAT(version, updated_at)");
        runAt("2026-12-30T11:59");
        assertThat(told(supervisor)).isZero();
        runAt("2026-12-30T12:00");
        job.run();
        assertThat(told(supervisor)).isEqualTo(1);
        // A person who has the ticket open can still save.
        assertThat(column(ticketNo, "CONCAT(version, updated_at)")).isEqualTo(before);

        act(logIn(supervisor), ticketNo, "start-review", "").andExpect(status().isOk());
        runAt("2026-12-30T14:00");
        assertThat(told(supervisor)).isEqualTo(2);
    }

    @Test
    void onlyWorkingTimeCounts() throws Exception {
        clock.set(at("2026-12-31T17:00"));
        submit(logIn(reporter), "Thursday evening");
        runAt("2027-01-02T12:00");
        assertThat(told(supervisor)).isZero();
        runAt("2027-01-03T09:59");
        assertThat(told(supervisor)).isZero();
        runAt("2027-01-03T10:00");
        assertThat(told(supervisor)).isEqualTo(1);
    }

    @Test
    void nothingIsLateWhileTheRootUserOwesAnAnswer() throws Exception {
        String ticketNo = submit(root, "New");
        Browser boss = logIn(supervisor);
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "ask-reporter", "\"question\":\"Which one?\"").andExpect(status().isOk());
        runAt("2026-12-30T17:00");
        assertThat(told(supervisor)).isZero();
    }

    @Test
    void aTicketThatMovedOnIsNotReminded() throws Exception {
        String ticketNo = submit(root, "New");
        Browser boss = logIn(supervisor);
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "solve-myself", "\"priority\":\"NORMAL\"").andExpect(status().isOk());
        runAt("2026-12-30T17:00");
        assertThat(told(supervisor)).isZero();
    }

    /** Without a backup, nobody would read it. The administrator can pass the ticket (UC8). */
    @Test
    void duringLeaveSomeoneElseIsTold() throws Exception {
        submit(root, "New");
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, '2026-12-30', '2026-12-31')").param(supervisor.getId()).update();
        runAt("2026-12-30T12:00");
        assertThat(told(clientAdmin)).isEqualTo(1);
    }

    @Test
    void whoeverTakesOverIsToldAndRemindedToo() throws Exception {
        String ticketNo = submit(root, "New");
        runAt("2026-12-30T12:00");
        AppUser next = person(Role.CLIENT_SUPERVISOR, client);
        logIn(clientAdmin).post("/users/" + supervisor.getId() + "/deactivate", "{\"takeOverUserId\":" + next.getId() + "}").andExpect(status().isNoContent());
        assertThat(jdbc.sql("SELECT title FROM notification WHERE user_id = ?").param(next.getId()).query(String.class).list()).containsExactly("You take over " + ticketNo);
        runAt("2026-12-30T13:59");
        assertThat(told(next)).isZero();
        runAt("2026-12-30T14:00");
        assertThat(told(next)).isEqualTo(1);
    }

    @Test
    void twoJobsSendOneReminder() throws Exception {
        submit(root, "New");
        clock.set(at("2026-12-30T12:00"));
        Work run = job::run;
        together(List.of(run, run, run, run));
        job.run();
        assertThat(told(supervisor)).isEqualTo(1);
    }
}
