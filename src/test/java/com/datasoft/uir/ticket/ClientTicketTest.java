package com.datasoft.uir.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.Role;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.JsonNode;

/** UC7 to UC9, and the lines of "Done when" of phase 4. */
class ClientTicketTest extends TicketFlow {

    @Autowired
    Backups backups;

    private Browser root;
    private Browser boss;
    private Browser fixer;

    @BeforeEach
    void company() throws Exception {
        newCompany();
        root = logIn(reporter);
        boss = logIn(supervisor);
        fixer = logIn(solver);
    }

    // ---- submit

    @Test
    void fortyTicketsAtTheSameMomentGetFortyNumbers() throws Exception {
        List<Callable<String>> work = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            Browser browser = logInQuickly();
            work.add(() -> submit(browser, "Same moment"));
        }
        List<String> numbers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(40)) {
            for (Future<String> done : threads.invokeAll(work)) {
                numbers.add(done.get());
            }
        }
        assertThat(numbers).doesNotHaveDuplicates().hasSize(40).allMatch(number -> number.matches("UIR-2026-\\d{5}"));
    }

    /** The same session, so 40 logins are not needed. */
    private Browser logInQuickly() throws Exception {
        Browser copy = new Browser();
        copy.session = root.session;
        copy.get("/csrf");
        return copy;
    }

    @Test
    void aNewTicketGoesToTheSupervisorWithItsFiles() throws Exception {
        long file = root.read(root.upload("/files", new MockMultipartFile("file", "white-page.txt", null, "Error 12".getBytes()))).path("id").asLong();
        long draft = root.read(root.post("/ticket-drafts", "{\"title\":\"Half\",\"fileIds\":[" + file + "]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.files[0].name").value("white-page.txt"))).path("id").asLong();

        String ticketNo = root.read(root.post("/tickets", newTicketBody("Page stays white", ",\"fileIds\":[%d],\"draftId\":%d".formatted(file, draft)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.view").value("CLIENT")).andExpect(jsonPath("$.status").value("NEW"))
                .andExpect(jsonPath("$.priority").value("HIGH")).andExpect(jsonPath("$.priorityIsFinal").value(false))
                .andExpect(jsonPath("$.withNow").value(supervisor.getFullName() + ", Client Supervisor"))
                .andExpect(jsonPath("$.files[0].id").value(file))).path("ticketNo").asString();

        root.get("/ticket-drafts").andExpect(jsonPath("$.total").value(0));
        boss.get("/files/" + file).andExpect(status().isOk()).andExpect(content().bytes("Error 12".getBytes()));
        assertThat(jdbc.sql("SELECT CONCAT(n.type, ' ', n.level, ' ', n.title) FROM notification n WHERE n.user_id = ?").param(supervisor.getId()).query(String.class).list())
                .containsExactly("NEEDS_ME IMPORTANT New ticket from " + reporter.getFullName() + ": " + ticketNo);
        // The same file cannot go to a second ticket.
        root.post("/tickets", newTicketBody("Again", ",\"fileIds\":[" + file + "]")).andExpect(status().is(422));
    }

    /** The same draft in two windows, sent at the same moment. */
    @Test
    void oneFileNeverGoesToTwoTickets() throws Exception {
        for (int round = 0; round < 3; round++) {
            long file = root.read(root.upload("/files", new MockMultipartFile("file", "a.txt", null, "Error".getBytes()))).path("id").asLong();
            List<Callable<Integer>> both = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                Browser browser = logInQuickly();
                both.add(() -> browser.post("/tickets", newTicketBody("Twice", ",\"fileIds\":[" + file + "]")).andReturn().getResponse().getStatus());
            }
            List<Integer> answers = new ArrayList<>();
            try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
                for (Future<Integer> done : threads.invokeAll(both)) {
                    answers.add(done.get());
                }
            }
            assertThat(answers).containsExactlyInAnyOrder(200, 422);
        }
    }

    /** Every text may be as long as the form allows. */
    @Test
    void theLongestTextsAreSaved() throws Exception {
        String longest = "ü".repeat(5000);
        String ticketNo = submit(root, "T".repeat(200));
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "ask-reporter", "\"question\":\"" + longest + "\"").andExpect(status().isOk());
        act(root, ticketNo, "answer-reporter", "\"answer\":\"" + longest + "\"").andExpect(status().isOk());
        act(boss, ticketNo, "assign-solver", "\"solverId\":%d,\"priority\":\"HIGH\",\"note\":\"%s\"".formatted(solver.getId(), longest)).andExpect(status().isOk());
        act(fixer, ticketNo, "hold-inside", "\"reason\":\"" + "ü".repeat(500) + "\"").andExpect(status().isOk());
        fixer.post("/tickets/" + ticketNo + "/notes", "{\"expectedVersion\":%d,\"visibility\":\"CLIENT\",\"text\":\"%s\"}".formatted(version(ticketNo), longest)).andExpect(status().isOk());
        act(fixer, ticketNo, "solve-inside", "\"solutionNote\":\"" + longest + "\"").andExpect(status().isOk());
        String second = submit(root, "Second");
        act(boss, second, "start-review", "");
        act(boss, second, "reject", "\"reason\":\"" + "ü".repeat(1000) + "\"").andExpect(status().isOk());
        root.get("/tickets/" + second + "/tracking").andExpect(jsonPath("$.updates[0].message").value("Rejected it: " + "ü".repeat(1000)));
    }

    @Test
    void datesFarAwayAreRefused() throws Exception {
        String ticketNo = submit(root, "Printer");
        act(boss, ticketNo, "start-review", "");
        for (String date : List.of("2099-01-01T00:00:00Z", "+999999999-01-01T00:00:00Z")) {
            act(boss, ticketNo, "solve-myself", "\"priority\":\"HIGH\",\"dueAt\":\"" + date + "\"").andExpect(status().is4xxClientError());
        }
        for (String date : List.of("0001-01-01T00:00:00Z", "-999999999-01-01T00:00:00Z", "2027-01-01T00:00:00Z")) {
            root.post("/tickets", newTicketBody("T", ",\"issueStartedAt\":\"" + date + "\"")).andExpect(status().is4xxClientError());
        }
    }

    /** The client sees no name of the Overall Administrator, also not in notes and notifications. */
    @Test
    void stepsOfTheOverallAdministratorHaveNoNameForTheClient() throws Exception {
        String ticketNo = submit(root, "Printer");
        AppUser boss2 = person(Role.OVERALL_ADMIN, null);
        jdbc.sql("UPDATE app_user SET full_name = 'Zarathustra Nobody' WHERE id = ?").param(boss2.getId()).update();
        Browser admin = logIn(boss2);
        act(admin, ticketNo, "start-review", "\"adminReason\":\"By phone\"").andExpect(status().isOk());
        admin.post("/tickets/" + ticketNo + "/notes", "{\"expectedVersion\":%d,\"visibility\":\"CLIENT\",\"text\":\"Hello\",\"adminReason\":\"By phone\"}".formatted(version(ticketNo)));
        for (String path : List.of("", "/tracking", "/history")) {
            boss.get("/tickets/" + ticketNo + path).andExpect(status().isOk()).andExpect(content().string(not(containsString("Zarathustra"))))
                    .andExpect(content().string(not(containsString("By phone"))));
        }
        boss.get("/tickets/" + ticketNo).andExpect(jsonPath("$.notes[0].authorName").value("Datasoft team"));
        assertThat(jdbc.sql("SELECT title FROM notification WHERE user_id = ?").param(reporter.getId()).query(String.class).list()).isNotEmpty()
                .noneMatch(title -> title.contains("Zarathustra"));
    }

    @Test
    void aTicketNeedsAProductOfTheOwnCompanyAndASupervisor() throws Exception {
        long foreign = jdbc.sql("SELECT id FROM client_product WHERE client_id <> ? LIMIT 1").param(save(data -> data.ticket()).getClient().getId()).query(Long.class).single();
        long strange = save(data -> data.ticket()).getClientProduct().getId();
        root.post("/tickets", newTicketBody("T", "").replace("\"productId\":" + product.getId(), "\"productId\":" + strange)).andExpect(status().is(422));
        assertThat(foreign).isPositive();
        root.post("/tickets", newTicketBody("", "")).andExpect(status().isBadRequest());
        boss.post("/tickets", newTicketBody("T", "")).andExpect(status().isForbidden());
        jdbc.sql("UPDATE app_user SET supervisor_id = NULL WHERE id = ?").param(reporter.getId()).update();
        root.post("/tickets", newTicketBody("T", "")).andExpect(status().is(422)).andExpect(jsonPath("$.detail").value(containsString("no supervisor")));
    }

    @Test
    void duringLeaveTheBackupGetsTheTicket() throws Exception {
        AppUser backup = person(Role.CLIENT_SUPERVISOR, client);
        String before = submit(root, "Before the leave");
        jdbc.sql("UPDATE app_user SET backup_user_id = ? WHERE id = ?").params(backup.getId(), supervisor.getId()).update();
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, ?, ?)").params(supervisor.getId(), backups.today(), backups.today()).update();
        Browser standIn = logIn(backup);

        String during = submit(root, "During the leave");
        assertThat(column(during, "supervisor_id")).isEqualTo(backup.getId().toString());
        // Tickets from before the leave can be seen and handled too, and the history has the real person.
        act(standIn, before, "start-review", "").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW"));
        assertThat(jdbc.sql("SELECT actor_id FROM ticket_event e JOIN ticket t ON t.id = e.ticket_id WHERE t.ticket_no = ? ORDER BY e.id DESC LIMIT 1").param(before)
                .query(Long.class).single()).isEqualTo(backup.getId());

        clock.forward(Duration.ofDays(1));
        standIn = logIn(backup);
        standIn.get("/tickets/" + before).andExpect(status().isNotFound());
    }

    // ---- who sees it

    @Test
    void nobodyElseLearnsThatTheTicketExists() throws Exception {
        String ticketNo = submit(root, "Secret");
        var stranger = save(data -> data.client());
        List<AppUser> others = new ArrayList<>();
        for (Role role : List.of(Role.ROOT_USER, Role.CLIENT_SUPERVISOR, Role.INTERNAL_SOLVER, Role.CLIENT_ADMIN)) {
            others.add(person(role, stranger));
        }
        // The same company, but not their ticket.
        others.add(person(Role.ROOT_USER, client));
        others.add(person(Role.CLIENT_SUPERVISOR, client));
        others.add(solver);
        // Datasoft sees nothing before the ticket is sent.
        AppUser analyzer = person(Role.ISSUE_ANALYZER, null);
        jdbc.sql("INSERT INTO client_analyzer (client_id, analyzer_id, is_primary) VALUES (?, ?, TRUE)").params(client.getId(), analyzer.getId()).update();
        others.add(analyzer);
        for (Role role : List.of(Role.PROJECT_MANAGER, Role.DEVELOPER, Role.DATASOFT_ADMIN)) {
            others.add(person(role, null));
        }
        // Even when they are linked already: only sending opens the ticket for Datasoft.
        jdbc.sql("UPDATE ticket SET pm_id = ? WHERE ticket_no = ?").params(others.get(others.size() - 3).getId(), ticketNo).update();
        jdbc.sql("INSERT INTO ticket_assignment (ticket_id, developer_id, work_status, assigned_by, assigned_at) SELECT id, ?, 'TODO', ?, submitted_at FROM ticket WHERE ticket_no = ?")
                .params(others.get(others.size() - 2).getId(), others.get(others.size() - 3).getId(), ticketNo).update();
        long file = root.read(root.upload("/files", new MockMultipartFile("file", "a.txt", null, "Error".getBytes()))).path("id").asLong();
        root.post("/tickets", newTicketBody("With a file", ",\"fileIds\":[" + file + "]")).andExpect(status().isOk());
        for (AppUser other : others) {
            Browser browser = logIn(other);
            browser.get("/files/" + file).andExpect(status().isNotFound());
            for (String path : List.of("", "/tracking", "/choices")) {
                browser.get("/tickets/" + ticketNo + path).andExpect(status().isNotFound());
            }
            browser.get("/tickets?q=" + ticketNo).andExpect(jsonPath("$.total").value(0));
            act(browser, ticketNo, "start-review", "").andExpect(status().isNotFound());
            browser.post("/tickets/" + ticketNo + "/notes", "{\"expectedVersion\":0,\"visibility\":\"CLIENT\",\"text\":\"x\"}").andExpect(status().isNotFound());
        }
        logIn(clientAdmin).get("/tickets/" + ticketNo).andExpect(status().isOk());
        root.get("/tickets/UIR-2026-99999").andExpect(status().isNotFound());
    }

    @Test
    void aSimilarTicketOfSomeoneElseCannotBeOpened() throws Exception {
        String word = "Kaleidoskop" + System.nanoTime();
        submit(root, word + " is broken");
        AppUser colleague = person(Role.ROOT_USER, client);
        String path = "/tickets/similar?productId=" + product.getId() + "&text=" + word;
        logIn(colleague).get(path).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].canOpen").value(false))
                .andExpect(content().string(not(containsString(reporter.getFullName()))));
        root.get(path).andExpect(jsonPath("$[0].canOpen").value(true));
        logIn(person(Role.ROOT_USER, save(data -> data.client()))).get(path).andExpect(jsonPath("$.length()").value(0));
        // Only for the form of the Root User. A solver may see only the own tasks.
        fixer.get(path).andExpect(status().isForbidden());
        boss.get(path).andExpect(status().isForbidden());
    }

    // ---- the work

    @Test
    void theSolverSolvesIt() throws Exception {
        String ticketNo = submit(root, "Printer");
        act(boss, ticketNo, "start-review", "").andExpect(jsonPath("$.status").value("IN_REVIEW"));
        boss.get("/tickets/" + ticketNo + "/choices").andExpect(jsonPath("$.solvers[0].fullName").value(solver.getFullName()))
                .andExpect(jsonPath("$.solvers[0].openTasks").value(0)).andExpect(jsonPath("$.deadlines[0].within").value("Within 2 hours"))
                .andExpect(jsonPath("$.deadlines[1].dueAt").value("2026-12-31T04:00:00Z")).andExpect(jsonPath("$.deadlines[3].dueAt").isEmpty());
        // 10:00 in Dhaka, one working day of 9 hours later.
        act(boss, ticketNo, "assign-solver", "\"solverId\":%d,\"priority\":\"HIGH\",\"note\":\"Before lunch\"".formatted(solver.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITH_INTERNAL_SOLVER")).andExpect(jsonPath("$.dueAt").value("2026-12-31T04:00:00Z"))
                .andExpect(jsonPath("$.priorityIsFinal").value(true)).andExpect(jsonPath("$.notes[0].text").value("Before lunch"));
        assertThat(jdbc.sql("SELECT CONCAT(d.remind_50_at, ' ', d.remind_75_at, ' ', d.state) FROM ticket_deadline d JOIN ticket t ON t.id = d.ticket_id WHERE t.ticket_no = ?")
                .param(ticketNo).query(String.class).single()).isEqualTo("2026-12-30 08:30:00.000000 2026-12-30 10:45:00.000000 ACTIVE");

        act(fixer, ticketNo, "start-inside", "").andExpect(jsonPath("$.insideStarted").value(true));
        act(fixer, ticketNo, "hold-inside", "\"reason\":\"No spare part\"").andExpect(jsonPath("$.holdReasonText").value("No spare part"));
        assertThat(ticket(root, ticketNo).path("holdReasonText").isNull()).isTrue();
        act(fixer, ticketNo, "resume-inside", "").andExpect(jsonPath("$.holdReasonText").isEmpty());
        act(fixer, ticketNo, "solve-inside", "\"solutionNote\":\"New cable\"").andExpect(jsonPath("$.status").value("SOLVED"))
                .andExpect(jsonPath("$.withNow").value(reporter.getFullName() + ", Root User"));
        assertThat(jdbc.sql("SELECT d.state FROM ticket_deadline d JOIN ticket t ON t.id = d.ticket_id WHERE t.ticket_no = ?").param(ticketNo).query(String.class).single()).isEqualTo("MET");
        assertThat(column(ticketNo, "CONCAT(close_remind_at, ' ', auto_close_at)")).isEqualTo("2027-01-03 04:00:00.000000 2027-01-04 04:00:00.000000");

        JsonNode steps = root.read(root.get("/tickets/" + ticketNo + "/tracking")).path("steps");
        List<String> line = new ArrayList<>();
        steps.forEach(step -> line.add(step.path("label").asString() + " " + step.path("state").asString()));
        assertThat(line).containsExactly("Submitted DONE", "Reviewed DONE", "In Progress DONE", "Solved NOW", "Closed TODO");
    }

    @Test
    void theReporterSeesThatItWasSentBackButNotTheNote() throws Exception {
        String ticketNo = submit(root, "Printer");
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "assign-solver", "\"solverId\":%d,\"priority\":\"HIGH\",\"note\":\"Hidden order\"".formatted(solver.getId()));
        act(fixer, ticketNo, "send-back", "").andExpect(status().isBadRequest());
        act(fixer, ticketNo, "send-back", "\"note\":\"  \"").andExpect(status().isBadRequest());
        // The solver loses the ticket, so there is nothing to show.
        act(fixer, ticketNo, "send-back", "\"note\":\"Tried a hidden cable\"").andExpect(status().isOk()).andExpect(content().string(""));
        fixer.get("/tickets/" + ticketNo).andExpect(status().isNotFound());

        for (String path : List.of("", "/tracking")) {
            root.get("/tickets/" + ticketNo + path).andExpect(status().isOk()).andExpect(content().string(not(containsString("idden"))));
        }
        root.get("/tickets/" + ticketNo + "/tracking").andExpect(content().string(containsString("Sent it back to the supervisor")));
        root.get("/tickets/" + ticketNo + "/history").andExpect(status().isForbidden());
        boss.get("/tickets/" + ticketNo + "/history").andExpect(jsonPath("$.items[0].message").value("Sent it back: Tried a hidden cable"))
                .andExpect(jsonPath("$.items[0].actorName").value(solver.getFullName()));
        boss.get("/tickets/" + ticketNo).andExpect(jsonPath("$.status").value("IN_REVIEW")).andExpect(jsonPath("$.dueAt").isEmpty())
                .andExpect(jsonPath("$.priorityIsFinal").value(false)).andExpect(jsonPath("$.internalSolverName").isEmpty());
        assertThat(jdbc.sql("SELECT d.state FROM ticket_deadline d JOIN ticket t ON t.id = d.ticket_id WHERE t.ticket_no = ?").param(ticketNo).query(String.class).single()).isEqualTo("CANCELLED");
    }

    @Test
    void aSupervisorTakesTheTicketAndLaterChoosesSomeoneElse() throws Exception {
        String ticketNo = submit(root, "Printer");
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "solve-myself", "\"priority\":\"LOW\"").andExpect(status().is(422));
        act(boss, ticketNo, "solve-myself", "\"priority\":\"LOW\",\"dueAt\":\"2026-12-01T00:00:00Z\"").andExpect(status().is(422));
        act(boss, ticketNo, "solve-myself", "\"priority\":\"LOW\",\"dueAt\":\"2027-01-05T06:00:00Z\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.internalSolverName").value(supervisor.getFullName())).andExpect(jsonPath("$.insideStarted").value(true));
        act(boss, ticketNo, "send-back", "\"note\":\"I have no time\"").andExpect(jsonPath("$.status").value("IN_REVIEW"));
        act(boss, ticketNo, "assign-solver", "\"solverId\":%d,\"priority\":\"CRITICAL\"".formatted(solver.getId())).andExpect(jsonPath("$.status").value("WITH_INTERNAL_SOLVER"));
        assertThat(jdbc.sql("SELECT GROUP_CONCAT(CONCAT(d.cycle_no, d.state) ORDER BY d.cycle_no) FROM ticket_deadline d JOIN ticket t ON t.id = d.ticket_id WHERE t.ticket_no = ?")
                .param(ticketNo).query(String.class).single()).isEqualTo("1CANCELLED,2ACTIVE");
        // Only active solvers of the own company.
        AppUser stranger = person(Role.INTERNAL_SOLVER, save(data -> data.client()));
        String second = submit(root, "Second");
        act(boss, second, "start-review", "");
        for (AppUser wrong : List.of(stranger, supervisor, reporter)) {
            act(boss, second, "assign-solver", "\"solverId\":%d,\"priority\":\"HIGH\"".formatted(wrong.getId())).andExpect(status().is(422));
        }
    }

    @Test
    void questionAndAnswer() throws Exception {
        String ticketNo = submit(root, "Printer");
        act(boss, ticketNo, "start-review", "");
        act(boss, ticketNo, "ask-reporter", "\"question\":\"Which floor?\"").andExpect(jsonPath("$.withNow").value(reporter.getFullName() + ", Root User"));
        act(boss, ticketNo, "ask-reporter", "\"question\":\"Again?\"").andExpect(status().isConflict());
        long file = root.read(root.upload("/files", new MockMultipartFile("file", "floor.txt", null, "Floor 3".getBytes()))).path("id").asLong();
        act(root, ticketNo, "answer-reporter", "\"answer\":\"Floor 3\",\"fileIds\":[" + file + "]").andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[0].answer").value("Floor 3")).andExpect(jsonPath("$.questions[0].files[0].id").value(file));
        boss.get("/files/" + file).andExpect(status().isOk());
        fixer.get("/files/" + file).andExpect(status().isNotFound());

        // The supervisor may go on without an answer. The next question must still be possible.
        act(boss, ticketNo, "ask-reporter", "\"question\":\"Which room?\"").andExpect(status().isOk());
        act(boss, ticketNo, "solve-myself", "\"priority\":\"HIGH\"").andExpect(status().isOk());
        act(boss, ticketNo, "send-back", "\"note\":\"Not me\"").andExpect(status().isOk());
        act(boss, ticketNo, "ask-reporter", "\"question\":\"Third?\"").andExpect(status().isOk());
    }

    @Test
    void twoPeopleWithTheSameVersion() throws Exception {
        String ticketNo = submit(root, "Printer");
        act(boss, ticketNo, "start-review", "");
        long version = version(ticketNo);
        String path = "/tickets/" + ticketNo + "/actions/";
        List<Callable<Integer>> both = new ArrayList<>();
        for (String[] action : new String[][] {{"reject", "\"reason\":\"No\""}, {"solve-myself", "\"priority\":\"HIGH\""}}) {
            Browser browser = new Browser();
            browser.session = boss.session;
            browser.get("/csrf");
            both.add(() -> browser.post(path + action[0], "{\"expectedVersion\":" + version + "," + action[1] + "}").andReturn().getResponse().getStatus());
        }
        List<Integer> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            for (Future<Integer> done : threads.invokeAll(both)) {
                answers.add(done.get());
            }
        }
        assertThat(answers).containsExactlyInAnyOrder(200, 409);
        boss.post(path + "send-back", "{\"expectedVersion\":" + version + ",\"note\":\"x\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_TICKET"));
    }

    @Test
    void theClientAdministratorPassesATicket() throws Exception {
        String ticketNo = submit(root, "Printer");
        AppUser next = person(Role.CLIENT_SUPERVISOR, client);
        Browser admin = logIn(clientAdmin);
        jdbc.sql("UPDATE app_user SET backup_user_id = ? WHERE id = ?").params(next.getId(), supervisor.getId()).update();
        admin.get("/tickets/" + ticketNo + "/choices").andExpect(jsonPath("$.supervisorIsOnLeave").value(false)).andExpect(jsonPath("$.solvers").isEmpty())
                .andExpect(jsonPath("$.supervisors[0].fullName").value(next.getFullName())).andExpect(jsonPath("$.supervisors[0].isBackup").value(true));
        act(admin, ticketNo, "reassign-supervisor", "\"supervisorId\":" + supervisor.getId()).andExpect(status().is(422));
        act(admin, ticketNo, "reassign-supervisor", "\"supervisorId\":" + next.getId()).andExpect(jsonPath("$.supervisorName").value(next.getFullName()));
        boss.get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        logIn(next).get("/tickets/" + ticketNo).andExpect(status().isOk());
    }

    @Test
    void notesStayOnTheirSide() throws Exception {
        String ticketNo = submit(root, "Printer");
        String path = "/tickets/" + ticketNo + "/notes";
        boss.post(path, "{\"expectedVersion\":0,\"visibility\":\"DATASOFT\",\"text\":\"x\"}").andExpect(status().is(422));
        boss.post(path, "{\"expectedVersion\":0,\"visibility\":\"CLIENT\",\"text\":\"Call him\"}").andExpect(jsonPath("$.notes[0].text").value("Call him"));
        root.post(path, "{\"expectedVersion\":" + version(ticketNo) + ",\"visibility\":\"CLIENT\",\"text\":\"x\"}").andExpect(status().isForbidden());
        root.get("/tickets/" + ticketNo).andExpect(jsonPath("$.notes").isEmpty());
    }

    // ---- lists and drafts

    @Test
    void theListIsSortedAndFiltered() throws Exception {
        String high = submit(root, "First one");
        String critical = root.read(root.post("/tickets", newTicketBody("Second_one", "").replace("HIGH", "CRITICAL"))).path("ticketNo").asString();
        boss.get("/tickets?sort=PRIORITY").andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items[0].ticketNo").value(critical));
        boss.get("/tickets?sort=OLDEST").andExpect(jsonPath("$.items[0].ticketNo").value(high));
        boss.get("/tickets?priority=CRITICAL").andExpect(jsonPath("$.total").value(1));
        boss.get("/tickets?q=d_o").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].ticketNo").value(critical));
        boss.get("/tickets?status=CLOSED,SOLVED").andExpect(jsonPath("$.total").value(0));
        boss.get("/tickets?from=2026-12-30&to=2026-12-30").andExpect(jsonPath("$.total").value(2));
        boss.get("/tickets?from=2026-12-31").andExpect(jsonPath("$.total").value(0));
        boss.get("/tickets?size=1&page=1").andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.total").value(2));
        boss.get("/tickets?sort=title;DROP").andExpect(status().isBadRequest());
        act(boss, critical, "start-review", "");
        act(boss, critical, "solve-myself", "\"priority\":\"CRITICAL\"");
        clock.forward(Duration.ofMinutes(91));
        boss.get("/tickets?q=" + critical).andExpect(jsonPath("$.items[0].nearDeadline").value(true)).andExpect(jsonPath("$.items[0].late").value(false));
        clock.forward(Duration.ofMinutes(30));
        boss.get("/tickets?late=true").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].late").value(true));
        act(boss, critical, "solve-inside", "\"solutionNote\":\"Done\"");
        boss.get("/tickets?sort=PRIORITY").andExpect(jsonPath("$.items[0].ticketNo").value(high));
        boss.get("/tickets?late=false&status=NEW").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].ticketNo").value(high));
    }

    @Test
    void draftsBelongToOnePerson() throws Exception {
        long draft = root.read(root.post("/ticket-drafts", "{\"title\":\"Half\",\"urgency\":\"LOW\"}")).path("id").asLong();
        Browser colleague = logIn(person(Role.ROOT_USER, client));
        colleague.get("/ticket-drafts/" + draft).andExpect(status().isNotFound());
        colleague.write(HttpMethod.PUT, "/ticket-drafts/" + draft, "{}").andExpect(status().isNotFound());
        colleague.write(HttpMethod.DELETE, "/ticket-drafts/" + draft, null).andExpect(status().isNotFound());
        root.write(HttpMethod.PUT, "/ticket-drafts/" + draft, "{\"title\":\"More\",\"issueStartedAt\":\"2026-12-30T03:00:00Z\"}").andExpect(jsonPath("$.title").value("More"))
                .andExpect(jsonPath("$.issueStartedAt").value("2026-12-30T03:00:00Z")).andExpect(jsonPath("$.urgency").isEmpty());
        root.write(HttpMethod.DELETE, "/ticket-drafts/" + draft, null).andExpect(status().isNoContent());
        boss.get("/ticket-drafts").andExpect(status().isForbidden());
    }

    /** CLAUDE.md: ticket.status is changed only inside the ticket.action package. */
    @Test
    void onlyTheActionPackageChangesTheStatus() throws Exception {
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            List<String> found = new ArrayList<>();
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String text = Files.readString(file);
                boolean changes = text.contains(".setStatus(TicketStatus.") || text.matches("(?s).*\\bticket\\.setStatus\\(.*") || text.contains("UPDATE ticket SET");
                if (changes && !file.toString().replace('\\', '/').contains("/ticket/action/")) {
                    found.add(file.toString());
                }
            }
            assertThat(found).isEmpty();
        }
    }
}
