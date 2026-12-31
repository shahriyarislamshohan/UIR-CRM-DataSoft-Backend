package com.datasoft.uir.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.ticket.TicketFlow;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/** UC21, 11.1 and the lines of "Done when" of phase 10. */
class ChatTest extends TicketFlow {

    private final Map<Role, Browser> browsers = new LinkedHashMap<>();
    private AppUser second;
    private AppUser overall;

    @BeforeEach
    void company() throws Exception {
        newCompany();
        linkDatasoft();
        second = person(Role.DEVELOPER, null);
        overall = person(Role.OVERALL_ADMIN, null);
        jdbc.sql("INSERT INTO team_member (team_id, developer_id) VALUES (?, ?)").params(team, second.getId()).update();
        for (AppUser user : List.of(reporter, supervisor, solver, clientAdmin, analyzer, pm, developer, datasoftAdmin, overall)) {
            browsers.put(user.getRole(), logIn(user));
        }
    }

    private Browser as(Role role) {
        return browsers.get(role);
    }

    /** With both developers at work. */
    private String planned() throws Exception {
        String ticketNo = submit(as(Role.ROOT_USER), "SMS is late");
        act(as(Role.CLIENT_SUPERVISOR), ticketNo, "start-review", "");
        act(as(Role.CLIENT_SUPERVISOR), ticketNo, "send-to-datasoft", "\"productId\":" + product.getId()).andExpect(status().isOk());
        act(as(Role.ISSUE_ANALYZER), ticketNo, "route-to-pm", "\"teamId\":" + team + ",\"pmId\":" + pm.getId()).andExpect(status().isOk());
        act(as(Role.PROJECT_MANAGER), ticketNo, "plan", "\"priority\":\"HIGH\",\"developerIds\":[%d,%d]".formatted(developer.getId(), second.getId())).andExpect(status().isOk());
        return ticketNo;
    }

    private static String path(String ticketNo, ChatChannel channel) {
        return "/tickets/" + ticketNo + "/chats/" + channel + "/messages";
    }

    private ResultActions send(Browser browser, String ticketNo, ChatChannel channel, String text) throws Exception {
        return browser.post(path(ticketNo, channel), "{\"clientMessageId\":\"%s\",\"text\":\"%s\"}".formatted(UUID.randomUUID(), text));
    }

    private List<String> titles(AppUser user) {
        return jdbc.sql("SELECT title FROM notification WHERE user_id = ? ORDER BY id").param(user.getId()).query(String.class).list();
    }

    // ---- who gets in

    /** Written again from the table in 11.1. */
    private static final Map<ChatChannel, Set<Role>> TABLE = new EnumMap<>(Map.of(
            ChatChannel.REPORTER_SUPERVISOR, EnumSet.of(Role.ROOT_USER, Role.CLIENT_SUPERVISOR),
            ChatChannel.SUPERVISOR_SOLVER, EnumSet.of(Role.CLIENT_SUPERVISOR, Role.INTERNAL_SOLVER),
            ChatChannel.CLIENT_DATASOFT, EnumSet.of(Role.CLIENT_SUPERVISOR, Role.ISSUE_ANALYZER),
            ChatChannel.ANALYZER_PM, EnumSet.of(Role.ISSUE_ANALYZER, Role.PROJECT_MANAGER),
            ChatChannel.PM_DEVELOPER, EnumSet.of(Role.PROJECT_MANAGER, Role.DEVELOPER)));

    @Test
    void everyRoleOnEveryChannel() throws Exception {
        String ticketNo = planned();
        // Nobody inside works on it at this moment. For the table, everyone has a place in the ticket.
        jdbc.sql("UPDATE ticket SET internal_solver_id = ? WHERE ticket_no = ?").params(solver.getId(), ticketNo).update();
        List<String> wrong = new ArrayList<>();
        for (ChatChannel channel : ChatChannel.values()) {
            long file = 0;
            for (Role role : browsers.keySet()) {
                boolean in = TABLE.get(channel).contains(role);
                int write = send(as(role), ticketNo, channel, "Hello from " + role).andReturn().getResponse().getStatus();
                int read = as(role).get(path(ticketNo, channel)).andReturn().getResponse().getStatus();
                if (write != (in ? 200 : 404) || read != (in ? 200 : 404)) {
                    wrong.add(role + " in " + channel + ": write " + write + ", read " + read);
                }
                if (in && file == 0) {
                    file = upload(as(role), "proof.txt");
                    as(role).post(path(ticketNo, channel), "{\"clientMessageId\":\"%s\",\"fileIds\":[%d]}".formatted(UUID.randomUUID(), file)).andExpect(status().isOk());
                }
            }
            for (Role role : browsers.keySet()) {
                int download = as(role).get("/files/" + file).andReturn().getResponse().getStatus();
                if (download != (TABLE.get(channel).contains(role) ? 200 : 404)) {
                    wrong.add(role + " gets the file of " + channel + ": " + download);
                }
            }
        }
        assertThat(wrong).isEmpty();
        // The list of the ticket says the same.
        for (Role role : browsers.keySet()) {
            List<String> found = new ArrayList<>();
            JsonNode list = as(role).read(as(role).get("/tickets/" + ticketNo + "/chats").andExpect(status().isOk()));
            list.forEach(row -> found.add(row.path("channel").asString()));
            assertThat(found).as(role.name()).containsExactlyInAnyOrderElementsOf(TABLE.entrySet().stream().filter(line -> line.getValue().contains(role)).map(line -> line.getKey().name()).toList());
            assertThat(as(role).read(as(role).get("/chats")).path("total").asInt()).as(role.name()).isEqualTo(found.size());
        }
    }

    @Test
    void anotherPersonOfTheSameRoleDoesNotGetIn() throws Exception {
        String ticketNo = planned();
        send(as(Role.CLIENT_SUPERVISOR), ticketNo, ChatChannel.CLIENT_DATASOFT, "Hello").andExpect(status().isOk());
        AppUser lamia = person(Role.ISSUE_ANALYZER, null);
        jdbc.sql("INSERT INTO client_analyzer (client_id, analyzer_id, is_primary) VALUES (?, ?, FALSE)").params(client.getId(), lamia.getId()).update();
        for (AppUser stranger : List.of(lamia, person(Role.CLIENT_SUPERVISOR, client), person(Role.ROOT_USER, client), person(Role.PROJECT_MANAGER, null), person(Role.DEVELOPER, null))) {
            Browser browser = logIn(stranger);
            for (ChatChannel channel : ChatChannel.values()) {
                browser.get(path(ticketNo, channel)).andExpect(status().isNotFound());
            }
            browser.get("/chats").andExpect(jsonPath("$.total").value(0));
        }
        // Also not that the ticket exists: the answer is the same as for a wrong number.
        String unsent = submit(as(Role.ROOT_USER), "Private");
        AppUser other = person(Role.ROOT_USER, save(data -> data.client()));
        for (Browser browser : List.of(logIn(other), as(Role.ISSUE_ANALYZER), as(Role.DATASOFT_ADMIN), as(Role.DEVELOPER))) {
            browser.get("/tickets/" + unsent + "/chats").andExpect(status().isNotFound());
        }
        logIn(other).get("/tickets/" + ticketNo + "/chats").andExpect(status().isNotFound());
        as(Role.CLIENT_ADMIN).get("/tickets/" + unsent + "/chats").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    /** A PM of another team who is asked in a dispute talks with the Analyzer, and never with the developers. */
    @Test
    void thePmWhoIsAskedTalksOnlyWithTheAnalyzer() throws Exception {
        String ticketNo = planned();
        AppUser asked = person(Role.PROJECT_MANAGER, null);
        jdbc.sql("INSERT INTO ticket_return (ticket_id, reason, returned_by, returned_at) SELECT id, 'R', ?, submitted_at FROM ticket WHERE ticket_no = ?").params(analyzer.getId(), ticketNo).update();
        jdbc.sql("""
                INSERT INTO ticket_dispute (ticket_id, return_id, stage, client_reason, opened_by, opened_at, recheck_pm_id, pm_asked_at)
                SELECT t.id, r.id, 'RECHECK', 'C', ?, t.submitted_at, ?, t.submitted_at FROM ticket t JOIN ticket_return r ON r.ticket_id = t.id WHERE t.ticket_no = ?""")
                .params(supervisor.getId(), asked.getId(), ticketNo).update();
        Browser browser = logIn(asked);
        send(browser, ticketNo, ChatChannel.ANALYZER_PM, "I look at it").andExpect(status().isOk());
        assertThat(titles(analyzer)).contains("New message in " + ticketNo);
        browser.get(path(ticketNo, ChatChannel.PM_DEVELOPER)).andExpect(status().isNotFound());
        browser.get("/tickets/" + ticketNo + "/chats").andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void whenTheTicketGoesBackThePmAndTheDevelopersLoseTheirChats() throws Exception {
        String ticketNo = planned();
        send(as(Role.PROJECT_MANAGER), ticketNo, ChatChannel.PM_DEVELOPER, "Start").andExpect(status().isOk());
        send(as(Role.ISSUE_ANALYZER), ticketNo, ChatChannel.ANALYZER_PM, "Hello").andExpect(status().isOk());
        act(as(Role.OVERALL_ADMIN), ticketNo, "admin-set-status", "\"holder\":\"CLIENT_SUPERVISOR\",\"adminReason\":\"x\"").andExpect(status().isOk());
        for (ChatChannel channel : List.of(ChatChannel.ANALYZER_PM, ChatChannel.PM_DEVELOPER)) {
            as(Role.PROJECT_MANAGER).get(path(ticketNo, channel)).andExpect(status().isNotFound());
            as(Role.DEVELOPER).get(path(ticketNo, channel)).andExpect(status().isNotFound());
        }
        // The Analyzer keeps the old text, but nobody is there to write to.
        as(Role.ISSUE_ANALYZER).get(path(ticketNo, ChatChannel.ANALYZER_PM)).andExpect(status().isOk()).andExpect(jsonPath("$.canWrite").value(false)).andExpect(jsonPath("$.closed").value(false));
    }

    @Test
    void newPeopleOfEveryRoleReadTheOldMessages() throws Exception {
        String ticketNo = planned();
        send(as(Role.CLIENT_SUPERVISOR), ticketNo, ChatChannel.CLIENT_DATASOFT, "Old one").andExpect(status().isOk());
        send(as(Role.ISSUE_ANALYZER), ticketNo, ChatChannel.ANALYZER_PM, "Old two").andExpect(status().isOk());
        AppUser boss = person(Role.CLIENT_SUPERVISOR, client);
        AppUser lamia = person(Role.ISSUE_ANALYZER, null);
        AppUser shihab = person(Role.PROJECT_MANAGER, null);
        jdbc.sql("INSERT INTO client_analyzer (client_id, analyzer_id, is_primary) VALUES (?, ?, FALSE)").params(client.getId(), lamia.getId()).update();
        jdbc.sql("INSERT INTO project_team (client_id, name, pm_id) VALUES (?, 'Second', ?)").params(client.getId(), shihab.getId()).update();
        act(as(Role.CLIENT_ADMIN), ticketNo, "reassign-supervisor", "\"supervisorId\":" + boss.getId()).andExpect(status().isOk());
        act(as(Role.DATASOFT_ADMIN), ticketNo, "reassign-analyzer", "\"analyzerId\":" + lamia.getId()).andExpect(status().isOk());
        act(as(Role.DATASOFT_ADMIN), ticketNo, "reassign-pm", "\"pmId\":" + shihab.getId()).andExpect(status().isOk());
        logIn(boss).get(path(ticketNo, ChatChannel.CLIENT_DATASOFT)).andExpect(content().string(containsString("Old one")));
        logIn(lamia).get(path(ticketNo, ChatChannel.CLIENT_DATASOFT)).andExpect(content().string(containsString("Old one")));
        logIn(shihab).get(path(ticketNo, ChatChannel.ANALYZER_PM)).andExpect(content().string(containsString("Old two")));
        as(Role.CLIENT_SUPERVISOR).get(path(ticketNo, ChatChannel.CLIENT_DATASOFT)).andExpect(status().isNotFound());
        as(Role.ISSUE_ANALYZER).get(path(ticketNo, ChatChannel.CLIENT_DATASOFT)).andExpect(status().isNotFound());
        as(Role.PROJECT_MANAGER).get(path(ticketNo, ChatChannel.ANALYZER_PM)).andExpect(status().isNotFound());
    }

    @Test
    void aSupervisorWhoSolvesItHasTheChatOnlyWithAnotherSupervisor() throws Exception {
        String ticketNo = submit(as(Role.ROOT_USER), "Printer");
        act(as(Role.CLIENT_SUPERVISOR), ticketNo, "start-review", "");
        act(as(Role.CLIENT_SUPERVISOR), ticketNo, "solve-myself", "\"priority\":\"HIGH\"").andExpect(status().isOk());
        // Alone: nobody to talk to.
        as(Role.CLIENT_SUPERVISOR).get("/tickets/" + ticketNo + "/chats").andExpect(jsonPath("$", hasSize(1)));
        AppUser boss = person(Role.CLIENT_SUPERVISOR, client);
        act(as(Role.CLIENT_ADMIN), ticketNo, "reassign-supervisor", "\"supervisorId\":" + boss.getId()).andExpect(status().isOk());
        send(logIn(boss), ticketNo, ChatChannel.SUPERVISOR_SOLVER, "How is it?").andExpect(status().isOk());
        send(as(Role.CLIENT_SUPERVISOR), ticketNo, ChatChannel.SUPERVISOR_SOLVER, "Good").andExpect(status().isOk());
        as(Role.CLIENT_SUPERVISOR).get(path(ticketNo, ChatChannel.REPORTER_SUPERVISOR)).andExpect(status().isNotFound());
    }

    /** They still have the ticket on paper, but cannot open it. */
    @Test
    void anAnalyzerWhoLeftTheClientGetsNoMessages() throws Exception {
        String ticketNo = planned();
        jdbc.sql("DELETE FROM client_analyzer WHERE client_id = ?").param(client.getId()).update();
        send(as(Role.CLIENT_SUPERVISOR), ticketNo, ChatChannel.CLIENT_DATASOFT, "Hello").andExpect(status().is(422));
        assertThat(titles(analyzer)).noneMatch(title -> title.contains("message"));
    }

    /** The backup develops the same ticket. One message is one message. */
    @Test
    void aBackupWhoIsInTheChatTooCountsOnce() throws Exception {
        String ticketNo = planned();
        jdbc.sql("UPDATE app_user SET backup_user_id = ? WHERE id = ?").params(second.getId(), developer.getId()).update();
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, '2026-12-30', '2026-12-31')").param(developer.getId()).update();
        send(as(Role.PROJECT_MANAGER), ticketNo, ChatChannel.PM_DEVELOPER, "Hello").andExpect(status().isOk());
        assertThat(titles(second)).filteredOn(title -> title.contains("message")).containsExactly("New message in " + ticketNo);
        jdbc.sql("UPDATE app_user SET full_name = 'Rakibul Hasan' WHERE id = ?").param(developer.getId()).update();
        send(as(Role.PROJECT_MANAGER), ticketNo, ChatChannel.PM_DEVELOPER, "@Rakibul hello").andExpect(status().isOk());
        assertThat(titles(second)).filteredOn(title -> title.contains("message")).containsExactly("New message in " + ticketNo);
        assertThat(titles(second)).filteredOn(title -> title.contains("asks you")).hasSize(1);
    }

    @Test
    void theSharedChatOpensOnlyAfterSending() throws Exception {
        String ticketNo = submit(as(Role.ROOT_USER), "Printer");
        send(as(Role.CLIENT_SUPERVISOR), ticketNo, ChatChannel.CLIENT_DATASOFT, "Hello").andExpect(status().isNotFound());
        as(Role.CLIENT_SUPERVISOR).get("/tickets/" + ticketNo + "/chats").andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].channel").value("REPORTER_SUPERVISOR"))
                .andExpect(jsonPath("$[0].withName").value(reporter.getFullName())).andExpect(jsonPath("$[0].withRole").value("Root User"));
        // Without an Internal Solver, there is nobody to write to.
        send(as(Role.CLIENT_SUPERVISOR), ticketNo, ChatChannel.SUPERVISOR_SOLVER, "Hello").andExpect(status().is(422));
    }

    @Test
    void afterAReassignmentTheNewPersonReadsAndTheOldOneDoesNot() throws Exception {
        String ticketNo = planned();
        send(as(Role.PROJECT_MANAGER), ticketNo, ChatChannel.PM_DEVELOPER, "Start with the queue").andExpect(status().isOk());
        AppUser third = person(Role.DEVELOPER, null);
        jdbc.sql("INSERT INTO team_member (team_id, developer_id) VALUES (?, ?)").params(team, third.getId()).update();
        long file = upload(as(Role.PROJECT_MANAGER), "plan.txt");
        as(Role.PROJECT_MANAGER).post(path(ticketNo, ChatChannel.PM_DEVELOPER), "{\"clientMessageId\":\"%s\",\"text\":\"See this\",\"fileIds\":[%d]}".formatted(UUID.randomUUID(), file))
                .andExpect(status().isOk()).andExpect(jsonPath("$.files", hasSize(1)));
        as(Role.DEVELOPER).get("/files/" + file).andExpect(status().isOk());

        act(as(Role.PROJECT_MANAGER), ticketNo, "change-assignees", "\"developerIds\":[" + third.getId() + "]").andExpect(status().isOk());
        as(Role.DEVELOPER).get(path(ticketNo, ChatChannel.PM_DEVELOPER)).andExpect(status().isNotFound());
        as(Role.DEVELOPER).get("/files/" + file).andExpect(status().isNotFound());
        send(as(Role.DEVELOPER), ticketNo, ChatChannel.PM_DEVELOPER, "Wait").andExpect(status().isNotFound());
        logIn(third).get(path(ticketNo, ChatChannel.PM_DEVELOPER)).andExpect(status().isOk()).andExpect(content().string(containsString("Start with the queue")));
    }

    @Test
    void duringLeaveTheBackupReadsAndWrites() throws Exception {
        String ticketNo = submit(as(Role.ROOT_USER), "Printer");
        AppUser backup = person(Role.CLIENT_SUPERVISOR, client);
        jdbc.sql("UPDATE app_user SET backup_user_id = ? WHERE id = ?").params(backup.getId(), supervisor.getId()).update();
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, '2026-12-30', '2026-12-31')").param(supervisor.getId()).update();
        send(as(Role.ROOT_USER), ticketNo, ChatChannel.REPORTER_SUPERVISOR, "Hello").andExpect(status().isOk());
        assertThat(titles(backup)).contains("New message in " + ticketNo);
        send(logIn(backup), ticketNo, ChatChannel.REPORTER_SUPERVISOR, "I help").andExpect(status().isOk());
        as(Role.ROOT_USER).get(path(ticketNo, ChatChannel.REPORTER_SUPERVISOR)).andExpect(jsonPath("$.messages[1].senderName").value(backup.getFullName()));
    }

    // ---- names

    /** Two developers of one ticket never learn each other's name (4.4). The PM sees both. */
    @Test
    void developersDoNotSeeEachOther() throws Exception {
        String ticketNo = planned();
        Browser other = logIn(second);
        send(other, ticketNo, ChatChannel.PM_DEVELOPER, "I take the page").andExpect(status().isOk());
        for (String path : List.of(path(ticketNo, ChatChannel.PM_DEVELOPER), "/chats", "/tickets/" + ticketNo + "/chats", "/notifications")) {
            as(Role.DEVELOPER).get(path).andExpect(status().isOk()).andExpect(content().string(not(containsString(second.getFullName()))));
        }
        as(Role.DEVELOPER).get(path(ticketNo, ChatChannel.PM_DEVELOPER)).andExpect(jsonPath("$.messages[0].senderName").value("Development team")).andExpect(jsonPath("$.withName").value(pm.getFullName()))
                .andExpect(jsonPath("$.names", hasSize(1)));
        // Without a name, a developer still knows who writes: the PM, or which other developer.
        send(as(Role.PROJECT_MANAGER), ticketNo, ChatChannel.PM_DEVELOPER, "Good").andExpect(status().isOk());
        send(as(Role.DEVELOPER), ticketNo, ChatChannel.PM_DEVELOPER, "I take the server").andExpect(status().isOk());
        as(Role.DEVELOPER).get(path(ticketNo, ChatChannel.PM_DEVELOPER)).andExpect(jsonPath("$.otherDevelopers").value(true))
                .andExpect(jsonPath("$.messages[0].senderRole").value("Developer")).andExpect(jsonPath("$.messages[0].developerNumber").value(2))
                .andExpect(jsonPath("$.messages[1].senderName").value(pm.getFullName())).andExpect(jsonPath("$.messages[1].senderRole").value("Project Manager"))
                .andExpect(jsonPath("$.messages[1].developerNumber").value(nullValue())).andExpect(jsonPath("$.messages[2].fromMe").value(true));
        other.get(path(ticketNo, ChatChannel.PM_DEVELOPER)).andExpect(jsonPath("$.messages[2].developerNumber").value(1))
                .andExpect(content().string(not(containsString(developer.getFullName()))));
        as(Role.PROJECT_MANAGER).get(path(ticketNo, ChatChannel.PM_DEVELOPER)).andExpect(jsonPath("$.otherDevelopers").value(false)).andExpect(jsonPath("$.messages[0].developerNumber").value(nullValue()));
        as(Role.PROJECT_MANAGER).get(path(ticketNo, ChatChannel.PM_DEVELOPER)).andExpect(jsonPath("$.messages[0].senderName").value(second.getFullName())).andExpect(jsonPath("$.names", hasSize(2)));
        // Writing the name anyway tells nobody that it was right.
        send(as(Role.DEVELOPER), ticketNo, ChatChannel.PM_DEVELOPER, "@" + second.getFullName() + " hello").andExpect(status().isOk());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM chat_mention WHERE user_id = ?").param(second.getId()).query(Integer.class).single()).isZero();
    }

    @Test
    void aMentionReachesOnlyPeopleOfTheChat() throws Exception {
        String ticketNo = planned();
        jdbc.sql("UPDATE app_user SET full_name = 'Sadia Qorban' WHERE id = ?").param(analyzer.getId()).update();
        jdbc.sql("UPDATE app_user SET full_name = 'Arif Zaman' WHERE id = ?").param(pm.getId()).update();
        Browser boss = as(Role.CLIENT_SUPERVISOR);
        send(boss, ticketNo, ChatChannel.CLIENT_DATASOFT, "mail@sadia.example is not a mention, and @Sadian neither").andExpect(status().isOk());
        assertThat(titles(analyzer)).noneMatch(title -> title.contains("asks you"));
        send(boss, ticketNo, ChatChannel.CLIENT_DATASOFT, "@sadia please ask @Arif about the secret plan").andExpect(status().isOk());
        assertThat(titles(analyzer)).contains(supervisor.getFullName() + " asks you in the chat of " + ticketNo);
        assertThat(titles(pm)).noneMatch(title -> title.contains("asks you"));
        // The email has no text of the chat.
        assertThat(jdbc.sql("SELECT COUNT(*) FROM outbound_message WHERE CAST(payload AS CHAR) LIKE '%secret plan%'").query(Integer.class).single()).isZero();
    }

    // ---- write, edit, read

    @Test
    void theSameMessageTwiceIsSavedOnce() throws Exception {
        String ticketNo = submit(as(Role.ROOT_USER), "Printer");
        String body = "{\"clientMessageId\":\"%s\",\"text\":\"Hello\"}".formatted(UUID.randomUUID());
        List<Long> ids = java.util.Collections.synchronizedList(new ArrayList<>());
        AppUser[] twice = {reporter, reporter, reporter};
        List<Work> works = new ArrayList<>();
        for (AppUser user : twice) {
            Browser browser = logIn(user);
            works.add(() -> ids.add(browser.read(browser.post(path(ticketNo, ChatChannel.REPORTER_SUPERVISOR), body).andExpect(status().isOk())).path("id").asLong()));
        }
        together(works);
        assertThat(ids).hasSize(3).containsOnly(ids.getFirst());
        assertThat(titles(supervisor)).filteredOn(title -> title.contains("message")).containsExactly("New message in " + ticketNo);
        // The first answer was lost, and the person changed the text. The new text must not disappear.
        as(Role.ROOT_USER).post(path(ticketNo, ChatChannel.REPORTER_SUPERVISOR), body.replace("Hello", "Hello again")).andExpect(status().is(422));
        // The number of a message cannot be used to look into another chat.
        String other = submit(as(Role.ROOT_USER), "Scanner");
        as(Role.ROOT_USER).post(path(other, ChatChannel.REPORTER_SUPERVISOR), body).andExpect(status().is(422));
    }

    @Test
    void aMessageCanBeEditedForFiveMinutes() throws Exception {
        String ticketNo = submit(as(Role.ROOT_USER), "Printer");
        Browser root = as(Role.ROOT_USER);
        long id = root.read(send(root, ticketNo, ChatChannel.REPORTER_SUPERVISOR, "Helo").andExpect(jsonPath("$.canEdit").value(true))).path("id").asLong();
        root.write(HttpMethod.PUT, "/chat-messages/" + id, "{\"text\":\"Hello\"}").andExpect(status().isOk()).andExpect(jsonPath("$.text").value("Hello")).andExpect(jsonPath("$.editedAt").isNotEmpty());
        assertThat(jdbc.sql("SELECT old_body FROM chat_message_revision WHERE message_id = ?").param(id).query(String.class).list()).containsExactly("Helo");
        as(Role.CLIENT_SUPERVISOR).write(HttpMethod.PUT, "/chat-messages/" + id, "{\"text\":\"Mine\"}").andExpect(status().isNotFound());
        as(Role.CLIENT_SUPERVISOR).get(path(ticketNo, ChatChannel.REPORTER_SUPERVISOR)).andExpect(jsonPath("$.messages[0].canEdit").value(false)).andExpect(jsonPath("$.messages[0].fromMe").value(false));
        clock.forward(Duration.ofMinutes(5));
        root.write(HttpMethod.PUT, "/chat-messages/" + id, "{\"text\":\"Hello!\"}").andExpect(status().isOk());
        clock.forward(Duration.ofSeconds(1));
        root.write(HttpMethod.PUT, "/chat-messages/" + id, "{\"text\":\"Late\"}").andExpect(status().is(422));
        root.get(path(ticketNo, ChatChannel.REPORTER_SUPERVISOR)).andExpect(jsonPath("$.messages[0].text").value("Hello!")).andExpect(jsonPath("$.messages[0].canEdit").value(false));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM chat_message_revision WHERE message_id = ?").param(id).query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void theChatOfAClosedTicketIsReadOnly() throws Exception {
        String ticketNo = submit(as(Role.ROOT_USER), "Printer");
        Browser root = as(Role.ROOT_USER);
        long id = root.read(send(root, ticketNo, ChatChannel.REPORTER_SUPERVISOR, "Hello")).path("id").asLong();
        act(as(Role.CLIENT_SUPERVISOR), ticketNo, "start-review", "");
        act(as(Role.CLIENT_SUPERVISOR), ticketNo, "reject", "\"reason\":\"No\"").andExpect(status().isOk());
        send(root, ticketNo, ChatChannel.REPORTER_SUPERVISOR, "But").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TICKET_CLOSED"));
        root.write(HttpMethod.PUT, "/chat-messages/" + id, "{\"text\":\"x\"}").andExpect(status().isConflict());
        root.get(path(ticketNo, ChatChannel.REPORTER_SUPERVISOR)).andExpect(status().isOk()).andExpect(jsonPath("$.canWrite").value(false)).andExpect(jsonPath("$.closed").value(true))
                .andExpect(jsonPath("$.messages[0].canEdit").value(false));
    }

    @Test
    void unreadMessagesAreCountedAndOlderOnesComeInPages() throws Exception {
        String ticketNo = submit(as(Role.ROOT_USER), "Printer");
        for (int i = 1; i <= 53; i++) {
            send(as(Role.ROOT_USER), ticketNo, ChatChannel.REPORTER_SUPERVISOR, "Line " + i).andExpect(status().isOk());
        }
        Browser boss = as(Role.CLIENT_SUPERVISOR);
        boss.get("/chats").andExpect(jsonPath("$.items[0].unread").value(53)).andExpect(jsonPath("$.items[0].lastMessage").value("Line 53")).andExpect(jsonPath("$.items[0].lastFromMe").value(false));
        as(Role.ROOT_USER).get("/chats").andExpect(jsonPath("$.items[0].unread").value(0)).andExpect(jsonPath("$.items[0].lastFromMe").value(true));
        assertThat(titles(supervisor)).contains("53 new messages in " + ticketNo);

        String path = path(ticketNo, ChatChannel.REPORTER_SUPERVISOR);
        JsonNode page = boss.read(boss.get(path).andExpect(jsonPath("$.messages", hasSize(50))).andExpect(jsonPath("$.hasOlder").value(true)).andExpect(jsonPath("$.messages[49].text").value("Line 53")));
        long oldest = page.path("messages").path(0).path("id").asLong();
        boss.get(path + "?beforeId=" + oldest).andExpect(jsonPath("$.messages", hasSize(3))).andExpect(jsonPath("$.messages[0].text").value("Line 1")).andExpect(jsonPath("$.hasOlder").value(false));

        long newest = page.path("messages").path(49).path("id").asLong();
        String read = "/tickets/" + ticketNo + "/chats/REPORTER_SUPERVISOR/read";
        boss.post(read, "{\"lastReadMessageId\":" + newest + "}").andExpect(status().isNoContent());
        // A late answer of an older request does not bring the number back.
        boss.post(read, "{\"lastReadMessageId\":" + oldest + "}").andExpect(status().isNoContent());
        boss.get("/chats").andExpect(jsonPath("$.items[0].unread").value(0));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM notification WHERE user_id = ? AND read_at IS NULL AND type = 'CHAT_MESSAGE'").param(supervisor.getId()).query(Integer.class).single()).isZero();
        boss.post(read, "{\"lastReadMessageId\":999999999}").andExpect(status().isNotFound());
    }

    @Test
    void anEmptyMessageNeedsAFile() throws Exception {
        String ticketNo = submit(as(Role.ROOT_USER), "Printer");
        send(as(Role.ROOT_USER), ticketNo, ChatChannel.REPORTER_SUPERVISOR, "  ").andExpect(status().is(422));
        long file = upload(as(Role.ROOT_USER), "a.txt");
        String body = "{\"clientMessageId\":\"%s\",\"fileIds\":[%d]}";
        // The file of someone else cannot be attached.
        as(Role.CLIENT_SUPERVISOR).post(path(ticketNo, ChatChannel.REPORTER_SUPERVISOR), body.formatted(UUID.randomUUID(), file)).andExpect(status().is(422));
        as(Role.ROOT_USER).post(path(ticketNo, ChatChannel.REPORTER_SUPERVISOR), body.formatted(UUID.randomUUID(), file)).andExpect(status().isOk());
        as(Role.CLIENT_SUPERVISOR).get("/chats").andExpect(jsonPath("$.items[0].lastMessage").value("Sent a file"));
    }

    /** D8 is not confirmed, so nobody reads a private chat as administrator. */
    @Test
    void theOverallAdministratorReadsNoChat() throws Exception {
        String ticketNo = submit(as(Role.ROOT_USER), "Printer");
        send(as(Role.ROOT_USER), ticketNo, ChatChannel.REPORTER_SUPERVISOR, "Private").andExpect(status().isOk());
        Browser admin = as(Role.OVERALL_ADMIN);
        admin.get(path(ticketNo, ChatChannel.REPORTER_SUPERVISOR)).andExpect(status().isNotFound());
        admin.post("/admin/tickets/" + ticketNo + "/chats/REPORTER_SUPERVISOR/open", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
    }
}
