package com.datasoft.uir.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.ticket.TicketFlow;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

/** UC22, and the lines of "Done when" of phase 9. */
class NotificationTest extends TicketFlow {

    @Autowired
    Notifier notifier;
    @Autowired
    NotificationJob job;

    private Browser root;
    private Browser boss;

    @BeforeEach
    void company() throws Exception {
        newCompany();
        root = logIn(reporter);
        boss = logIn(supervisor);
    }

    @AfterEach
    void smsOff() {
        jdbc.sql("UPDATE app_setting SET setting_value = 'false' WHERE setting_key = 'notify.sms_enabled'").update();
    }

    private String critical() throws Exception {
        return root.read(root.post("/tickets", newTicketBody("Nobody can pay", "").replace("HIGH", "CRITICAL"))).path("ticketNo").asString();
    }

    private Ticket find(String ticketNo) {
        return em.createQuery("SELECT t FROM Ticket t WHERE t.ticketNo = :no", Ticket.class).setParameter("no", ticketNo).getSingleResult();
    }

    private List<String> emails(AppUser user) {
        return jdbc.sql("SELECT JSON_UNQUOTE(JSON_EXTRACT(payload, '$.subject')) FROM outbound_message WHERE recipient = ? AND template = 'NOTIFICATION' AND channel = 'EMAIL' ORDER BY id")
                .param(user.getEmail()).query(String.class).list();
    }

    private int unread(Browser browser) throws Exception {
        return browser.read(browser.get("/notifications/unread-count").andExpect(status().isOk())).path("unread").asInt();
    }

    // ---- the bell

    @Test
    void theBellShowsOnlyTheOwnLines() throws Exception {
        String ticketNo = submit(root, "Printer");
        JsonNode page = boss.read(boss.get("/notifications").andExpect(status().isOk()).andExpect(jsonPath("$.notifications", hasSize(1))).andExpect(jsonPath("$.hasOlder").value(false)));
        JsonNode line = page.path("notifications").path(0);
        assertThat(line.path("title").asString()).isEqualTo("New ticket from " + reporter.getFullName() + ": " + ticketNo);
        assertThat(line.path("ticketNo").asString()).isEqualTo(ticketNo);
        assertThat(line.path("read").asBoolean()).isFalse();
        assertThat(unread(boss)).isEqualTo(1);
        assertThat(unread(root)).isZero();

        // Nobody can touch the line of someone else.
        long id = line.path("id").asLong();
        root.post("/notifications/" + id + "/read", null).andExpect(status().isNotFound());
        root.get("/notifications?beforeId=" + id).andExpect(jsonPath("$.notifications", hasSize(0)));
        root.post("/notifications/read-all", null).andExpect(status().isNoContent());
        assertThat(unread(boss)).isEqualTo(1);

        boss.post("/notifications/" + id + "/read", null).andExpect(status().isNoContent());
        boss.post("/notifications/" + id + "/read", null).andExpect(status().isNoContent());
        assertThat(unread(boss)).isZero();
        boss.get("/notifications").andExpect(jsonPath("$.notifications[0].read").value(true));
    }

    @Test
    void olderLinesComeInPages() throws Exception {
        String ticketNo = submit(root, "Printer");
        save(data -> {
            Ticket ticket = find(ticketNo);
            for (int i = 1; i <= 24; i++) {
                notifier.tell(em.find(AppUser.class, supervisor.getId()), null, NotificationType.STATUS_CHANGED, NotificationLevel.SMALL, ticket, "Line " + i, null);
            }
            return null;
        });
        JsonNode first = boss.read(boss.get("/notifications").andExpect(jsonPath("$.notifications", hasSize(20))).andExpect(jsonPath("$.hasOlder").value(true)));
        long last = first.path("notifications").path(19).path("id").asLong();
        JsonNode second = boss.read(boss.get("/notifications?beforeId=" + last).andExpect(jsonPath("$.notifications", hasSize(5))).andExpect(jsonPath("$.hasOlder").value(false)));
        List<String> titles = new ArrayList<>();
        first.path("notifications").forEach(line -> titles.add(line.path("title").asString()));
        second.path("notifications").forEach(line -> titles.add(line.path("title").asString()));
        assertThat(titles).doesNotHaveDuplicates().hasSize(25).startsWith("Line 24").contains("Line 1");
        boss.post("/notifications/read-all", null).andExpect(status().isNoContent());
        assertThat(unread(boss)).isZero();
    }

    /** MySQL cannot save such times, so they must not reach it. */
    @Test
    void anImpossibleTimeForReadAllIsNoServerError() throws Exception {
        submit(root, "Printer");
        boss.post("/notifications/read-all?until=" + Long.MIN_VALUE, null).andExpect(status().isNoContent());
        assertThat(unread(boss)).isEqualTo(1);
        boss.post("/notifications/read-all?until=" + Long.MAX_VALUE, null).andExpect(status().isNoContent());
        assertThat(unread(boss)).isZero();
    }

    /** Opening the ticket is as good as opening the line. Other tickets stay new. */
    @Test
    void openingTheTicketReadsItsLines() throws Exception {
        String one = submit(root, "One");
        submit(root, "Two");
        save(data -> {
            notifier.tellChat(em.find(AppUser.class, supervisor.getId()), find(one), "REPORTER_SUPERVISOR");
            return null;
        });
        boss.post("/notifications/read-all?ticketNo=" + one, null).andExpect(status().isNoContent());
        // The other ticket and the chat.
        assertThat(unread(boss)).isEqualTo(2);
    }

    @Test
    void whenTheChangeFailsNothingIsSaved() throws Exception {
        String ticketNo = submit(root, "Printer");
        int before = emails(supervisor).size();
        assertThatThrownBy(() -> save(data -> {
            notifier.tell(em.find(AppUser.class, supervisor.getId()), null, NotificationType.NEEDS_ME, NotificationLevel.IMPORTANT, find(ticketNo), "Never", null);
            em.flush();
            throw new IllegalStateException("The change failed");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(emails(supervisor)).hasSize(before);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM notification WHERE user_id = ? AND title = 'Never'").param(supervisor.getId()).query(Integer.class).single()).isZero();
        // And without a transaction, nothing at all is possible.
        assertThatThrownBy(() -> notifier.tell(supervisor, null, NotificationType.NEEDS_ME, NotificationLevel.IMPORTANT, null, "Never", null))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    }

    @Test
    void tenChatMessagesAreOneLine() throws Exception {
        String ticketNo = submit(root, "Printer");
        boss.post("/notifications/read-all", null);
        for (int i = 0; i < 10; i++) {
            save(data -> {
                notifier.tellChat(em.find(AppUser.class, supervisor.getId()), find(ticketNo), "REPORTER_SUPERVISOR");
                return null;
            });
        }
        boss.get("/notifications").andExpect(jsonPath("$.notifications[0].count").value(10)).andExpect(jsonPath("$.notifications[0].title").value("10 new messages in " + ticketNo));
        assertThat(unread(boss)).isEqualTo(1);
        // After reading, a new line starts.
        boss.post("/notifications/read-all", null);
        save(data -> {
            notifier.tellChat(em.find(AppUser.class, supervisor.getId()), find(ticketNo), "REPORTER_SUPERVISOR");
            return null;
        });
        boss.get("/notifications").andExpect(jsonPath("$.notifications[0].title").value("New message in " + ticketNo)).andExpect(jsonPath("$.notifications[0].count").value(1));
        assertThat(emails(supervisor)).noneMatch(subject -> subject.contains("message"));
    }

    // ---- email and SMS

    @Test
    void importantOnesGoByEmailWithALink() throws Exception {
        String ticketNo = submit(root, "<b>Printer</b>");
        assertThat(emails(supervisor)).containsExactly("New ticket from " + reporter.getFullName() + ": " + ticketNo);
        codeFor(supervisor.getEmail());
        String html = mail.to(supervisor.getEmail()).getLast().html();
        assertThat(html).contains("/tickets/" + ticketNo + "\"", "&lt;b&gt;Printer").doesNotContain("<b>Printer");
        // A small update goes by no email.
        act(boss, ticketNo, "start-review", "");
        assertThat(unread(root)).isEqualTo(1);
        assertThat(emails(reporter)).isEmpty();
    }

    @Test
    void aLoginCodeDoesNotWaitBehindManyNotifications() throws Exception {
        String ticketNo = submit(root, "Printer");
        save(data -> {
            for (int i = 0; i < 60; i++) {
                notifier.tell(em.find(AppUser.class, supervisor.getId()), null, NotificationType.NEEDS_ME, NotificationLevel.IMPORTANT, find(ticketNo), "Many", null);
            }
            return null;
        });
        clock.forward(Duration.ofSeconds(1));
        Browser browser = new Browser();
        browser.post("/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(clientAdmin.getEmail(), PASSWORD));
        outbox.run();
        assertThat(mail.to(clientAdmin.getEmail())).hasSize(1);
    }

    @Test
    void someoneWithoutAPasswordGetsNoTicketEmails() throws Exception {
        jdbc.sql("UPDATE app_user SET status = 'INVITED' WHERE id = ?").param(supervisor.getId()).update();
        submit(root, "Printer");
        assertThat(emails(supervisor)).isEmpty();
    }

    @Test
    void smsGoesOutOnlyForCriticalOnesAndWhenItIsOn() throws Exception {
        jdbc.sql("UPDATE app_user SET phone = '01700000000' WHERE id = ?").param(supervisor.getId()).update();
        critical();
        String count = "SELECT COUNT(*) FROM outbound_message o JOIN notification n ON n.id = o.notification_id WHERE o.channel = 'SMS' AND n.user_id = ?";
        assertThat(jdbc.sql(count).param(supervisor.getId()).query(Integer.class).single()).isZero();
        jdbc.sql("UPDATE app_setting SET setting_value = 'true' WHERE setting_key = 'notify.sms_enabled'").update();
        critical();
        submit(root, "Printer");
        assertThat(jdbc.sql(count).param(supervisor.getId()).query(Integer.class).single()).isEqualTo(1);
        boss.get("/notification-preferences").andExpect(jsonPath("$[0].sms").value(true)).andExpect(jsonPath("$[2].sms").value(false));
    }

    // ---- own choices

    @Test
    void smallUpdatesCanBeTurnedOffAndCriticalOnesCannot() throws Exception {
        root.get("/notification-preferences").andExpect(jsonPath("$", hasSize(6))).andExpect(jsonPath("$[0].group").value("CRITICAL_TICKET")).andExpect(jsonPath("$[0].inAppLocked").value(true))
                .andExpect(jsonPath("$[0].emailLocked").value(true)).andExpect(jsonPath("$[4].group").value("STATUS_CHANGED")).andExpect(jsonPath("$[4].inApp").value(true))
                .andExpect(jsonPath("$[4].email").value(false)).andExpect(jsonPath("$[4].emailLocked").value(true));
        change(root, "STATUS_CHANGED", false, false).andExpect(status().isOk()).andExpect(jsonPath("$[4].inApp").value(false));
        change(boss, "NEEDS_ME", true, false).andExpect(status().isOk()).andExpect(jsonPath("$[2].email").value(false));
        for (String[] fixed : new String[][] {{"CRITICAL_TICKET", "false", "true"}, {"CRITICAL_TICKET", "true", "false"}, {"DEADLINE_MISSED", "true", "false"}, {"NEEDS_ME", "false", "true"},
                {"STATUS_CHANGED", "true", "true"}}) {
            change(boss, fixed[0], fixed[1].equals("true"), fixed[2].equals("true")).andExpect(status().is(422));
        }
        change(boss, "SOMETHING", true, true).andExpect(status().isBadRequest());

        String ticketNo = submit(root, "Printer");
        assertThat(unread(boss)).isEqualTo(1);
        assertThat(emails(supervisor)).isEmpty();
        act(boss, ticketNo, "start-review", "");
        assertThat(unread(root)).isZero();
        // Also a choice that was written into the database by hand cannot stop a critical one.
        jdbc.sql("INSERT INTO notification_preference (user_id, type, in_app, email) VALUES (?, 'CRITICAL_TICKET', FALSE, FALSE)").param(supervisor.getId()).update();
        critical();
        assertThat(unread(boss)).isEqualTo(2);
        assertThat(emails(supervisor)).hasSize(1);
    }

    private org.springframework.test.web.servlet.ResultActions change(Browser browser, String group, boolean inApp, boolean email) throws Exception {
        return browser.write(HttpMethod.PUT, "/notification-preferences", "{\"groups\":[{\"group\":\"%s\",\"inApp\":%s,\"email\":%s}]}".formatted(group, inApp, email));
    }

    // ---- nobody opens it

    private AppUser backup() {
        AppUser backup = person(Role.CLIENT_SUPERVISOR, client);
        jdbc.sql("UPDATE app_user SET backup_user_id = ? WHERE id = ?").params(backup.getId(), supervisor.getId()).update();
        return backup;
    }

    @Test
    void anUnopenedCriticalMessageIsSentAgainAndThenTheBackupIsTold() throws Exception {
        AppUser backup = backup();
        String ticketNo = critical();
        clock.forward(Duration.ofMinutes(9));
        job.run();
        assertThat(emails(supervisor)).hasSize(1);
        clock.forward(Duration.ofMinutes(1));
        Work run = job::run;
        together(List.of(run, run, run));
        job.run();
        assertThat(emails(supervisor)).hasSize(2);
        assertThat(unread(boss)).isEqualTo(1);
        assertThat(emails(backup)).isEmpty();
        clock.forward(Duration.ofMinutes(10));
        together(List.of(run, run, run));
        job.run();
        assertThat(emails(backup)).containsExactly("An urgent message was not opened: " + ticketNo);
        clock.forward(Duration.ofHours(5));
        job.run();
        assertThat(emails(supervisor)).hasSize(2);
        assertThat(emails(backup)).hasSize(1);
        // The backup sees the ticket only during leave days, so there is no link that does not work.
        logIn(backup).get("/notifications").andExpect(jsonPath("$.notifications[0].ticketNo").isEmpty());
    }

    @Test
    void openingItStopsEverything() throws Exception {
        AppUser backup = backup();
        String ticketNo = critical();
        boss.post("/notifications/read-all?ticketNo=" + ticketNo, null);
        clock.forward(Duration.ofHours(1));
        job.run();
        clock.forward(Duration.ofHours(1));
        job.run();
        assertThat(emails(supervisor)).hasSize(1);
        assertThat(emails(backup)).isEmpty();
    }

    @Test
    void aFinishedTicketDisturbsNobody() throws Exception {
        String ticketNo = critical();
        jdbc.sql("UPDATE ticket SET status = 'SOLVED' WHERE ticket_no = ?").param(ticketNo).update();
        clock.forward(Duration.ofMinutes(10));
        job.run();
        assertThat(emails(supervisor)).hasSize(1);
    }

    /** With "the work goes on", a ticket can be solved while both administrators still have to decide. */
    @Test
    void aDecisionAfterTheEndIsStillUrgent() throws Exception {
        String ticketNo = submit(root, "Printer");
        jdbc.sql("UPDATE ticket SET status = 'SOLVED', solved_at = '2026-12-30 03:59:00' WHERE ticket_no = ?").param(ticketNo).update();
        save(data -> {
            notifier.tell(em.find(AppUser.class, clientAdmin.getId()), null, NotificationType.CRITICAL_TICKET, NotificationLevel.CRITICAL, find(ticketNo), "A final decision is needed", null);
            return null;
        });
        clock.forward(Duration.ofMinutes(10));
        job.run();
        assertThat(emails(clientAdmin)).hasSize(2);
    }

    @Test
    void whoLostTheTicketIsNotDisturbedAgain() throws Exception {
        AppUser backup = backup();
        String ticketNo = critical();
        jdbc.sql("UPDATE ticket SET supervisor_id = ? WHERE ticket_no = ?").params(person(Role.CLIENT_SUPERVISOR, client).getId(), ticketNo).update();
        clock.forward(Duration.ofMinutes(10));
        job.run();
        clock.forward(Duration.ofMinutes(10));
        job.run();
        assertThat(emails(supervisor)).hasSize(1);
        assertThat(emails(backup)).isEmpty();
    }

    /** The message came before midnight, and the leave starts after it. */
    @Test
    void theBackupIsToldWhenTheLeaveStartsLater() throws Exception {
        AppUser backup = backup();
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, '2026-12-31', '2026-12-31')").param(supervisor.getId()).update();
        clock.set(java.time.Instant.parse("2026-12-30T17:50:00Z"));
        root = logIn(reporter);
        String ticketNo = critical();
        clock.forward(Duration.ofMinutes(11));
        job.run();
        clock.forward(Duration.ofMinutes(10));
        job.run();
        assertThat(emails(backup)).containsExactly("An urgent message was not opened: " + ticketNo);
    }

    /** What came after the page was loaded was not seen. */
    @Test
    void markAllReadsOnlyWhatWasOnThePage() throws Exception {
        submit(root, "One");
        String until = boss.read(boss.get("/notifications")).path("notifications").path(0).path("updatedAt").asString();
        clock.forward(Duration.ofMinutes(1));
        critical();
        boss.post("/notifications/read-all?until=" + until, null).andExpect(status().isNoContent());
        assertThat(unread(boss)).isEqualTo(1);
    }

    @Test
    void duringLeaveTheBackupIsToldOnlyOnce() throws Exception {
        AppUser backup = backup();
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, '2026-12-30', '2026-12-31')").param(supervisor.getId()).update();
        // D1: the ticket itself goes to the backup, and the supervisor is not disturbed.
        String ticketNo = critical();
        logIn(backup).post("/notifications/read-all", null);
        clock.forward(Duration.ofMinutes(10));
        job.run();
        clock.forward(Duration.ofMinutes(10));
        job.run();
        assertThat(emails(backup)).containsExactly("New ticket from " + reporter.getFullName() + ": " + ticketNo);
    }
}
