package com.datasoft.uir.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.FlowTest;
import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.CurrentUserService;
import com.datasoft.uir.client.Client;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAssignment;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

class UsersTest extends FlowTest {

    @Autowired
    UserAdmin admin;
    @Autowired
    CurrentUserService currentUsers;
    @Autowired
    Backups backups;

    private Client client() {
        return save(data -> data.client());
    }

    private static String email() {
        return "new" + System.nanoTime() + "@example.com";
    }

    private static String newUser(String email, Role role, Long clientId, Long supervisorId) {
        return "{\"fullName\":\"Tanvir Islam\",\"email\":\"%s\",\"role\":\"%s\",\"clientId\":%s,\"supervisorId\":%s}"
                .formatted(email, role, clientId, supervisorId);
    }

    private static String change(long version, String name, Role role, Long supervisorId, Long backupId) {
        return "{\"expectedVersion\":%d,\"fullName\":\"%s\",\"role\":\"%s\",\"supervisorId\":%s,\"backupUserId\":%s}"
                .formatted(version, name, role, supervisorId, backupId);
    }

    private long version(AppUser user) {
        return jdbc.sql("SELECT version FROM app_user WHERE id = ?").param(user.getId()).query(Long.class).single();
    }

    private String column(long userId, String name) {
        return jdbc.sql("SELECT " + name + " FROM app_user WHERE id = ?").param(userId).query(String.class).single();
    }

    // ---- companies are apart

    @Test
    void anAdministratorCannotReadOrChangeThePeopleOfAnotherCompany() throws Exception {
        Client bkash = client();
        Client abBank = client();
        AppUser stranger = person(Role.CLIENT_SUPERVISOR, abBank);
        AppUser developer = person(Role.DEVELOPER, null);
        AppUser own = person(Role.CLIENT_SUPERVISOR, bkash);
        Browser admin = logIn(person(Role.CLIENT_ADMIN, bkash));

        for (String path : List.of("/users?size=100", "/users?size=100&clientId=" + abBank.getId())) {
            admin.get(path).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
                    .andExpect(jsonPath("$.items[?(@.clientId != %d)]".formatted(bkash.getId())).isEmpty());
        }
        for (AppUser other : List.of(stranger, developer)) {
            String path = "/users/" + other.getId();
            admin.write(HttpMethod.PUT, path, change(0, "Hacked", Role.CLIENT_SUPERVISOR, null, null)).andExpect(status().isNotFound());
            admin.get(path + "/deactivation-check").andExpect(status().isNotFound());
            admin.post(path + "/deactivate", "{}").andExpect(status().isNotFound());
            admin.post(path + "/activate", null).andExpect(status().isNotFound());
            admin.post(path + "/resend-invite", null).andExpect(status().isNotFound());
            admin.write(HttpMethod.PUT, path + "/backup", "{\"backupUserId\":null}").andExpect(status().isNotFound());
            admin.write(HttpMethod.PUT, path + "/leave", "{\"periods\":[]}").andExpect(status().isNotFound());
            assertThat(column(other.getId(), "full_name")).isEqualTo(other.getFullName());
        }

        // The company in the request is not used.
        String email = email();
        admin.post("/users", newUser(email, Role.INTERNAL_SOLVER, abBank.getId(), null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.clientId").value(bkash.getId())).andExpect(jsonPath("$.status").value("INVITED"));
        assertThat(linkTokenFor(email)).isNotEmpty();
        // People of another company cannot be a supervisor or a backup.
        admin.post("/users", newUser(email(), Role.ROOT_USER, null, stranger.getId())).andExpect(status().is(422));
        admin.write(HttpMethod.PUT, "/users/" + own.getId() + "/backup", "{\"backupUserId\":" + stranger.getId() + "}").andExpect(status().is(422));
        admin.get("/clients").andExpect(status().isForbidden());
        admin.get("/teams").andExpect(status().isForbidden());
        admin.get("/admin/settings").andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"ISSUE_ANALYZER", "PROJECT_MANAGER", "DEVELOPER", "DATASOFT_ADMIN", "OVERALL_ADMIN"})
    void aClientAdministratorCannotGiveADatasoftRole(Role role) throws Exception {
        Client client = client();
        AppUser solver = person(Role.INTERNAL_SOLVER, client);
        Browser admin = logIn(person(Role.CLIENT_ADMIN, client));
        String email = email();
        admin.post("/users", newUser(email, role, null, null)).andExpect(status().isForbidden());
        admin.write(HttpMethod.PUT, "/users/" + solver.getId(), change(version(solver), "X", role, null, null)).andExpect(status().isForbidden());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM app_user WHERE email = ?").param(email).query(Integer.class).single()).isZero();
        assertThat(column(solver.getId(), "role")).isEqualTo("INTERNAL_SOLVER");
    }

    @Test
    void theDatasoftAdministratorManagesOnlyDatasoftPeople() throws Exception {
        AppUser boss = person(Role.OVERALL_ADMIN, null);
        AppUser clientPerson = person(Role.CLIENT_ADMIN, client());
        Browser admin = logIn(person(Role.DATASOFT_ADMIN, null));

        admin.post("/users", newUser(email(), Role.OVERALL_ADMIN, null, null)).andExpect(status().isForbidden());
        admin.post("/users", newUser(email(), Role.CLIENT_ADMIN, clientPerson.getClient().getId(), null)).andExpect(status().isForbidden());
        for (AppUser other : List.of(boss, clientPerson)) {
            admin.post("/users/" + other.getId() + "/deactivate", "{}").andExpect(status().isNotFound());
        }
        admin.get("/users?role=OVERALL_ADMIN").andExpect(jsonPath("$.total").value(0));
        admin.get("/users?role=CLIENT_ADMIN").andExpect(jsonPath("$.total").value(0));
        admin.post("/users", newUser(email(), Role.DEVELOPER, null, null)).andExpect(status().isOk());
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"ROOT_USER", "CLIENT_SUPERVISOR", "INTERNAL_SOLVER", "ISSUE_ANALYZER", "PROJECT_MANAGER", "DEVELOPER"})
    void otherRolesSeeNoMembersPage(Role role) throws Exception {
        Browser browser = logIn(person(role, role.side() == Side.CLIENT ? client() : null));
        for (String path : List.of("/users", "/users/import/template", "/clients", "/products", "/teams", "/admin/role-permissions", "/admin/sla-policies",
                "/admin/working-hours", "/admin/holidays", "/admin/settings", "/admin/audit-log")) {
            browser.get(path).andExpect(status().isForbidden());
        }
        browser.post("/users", newUser(email(), role, null, null)).andExpect(status().isForbidden());
    }

    // ---- changing

    @Test
    void aLoginIsNoChangeOfThePerson() throws Exception {
        Client client = client();
        AppUser user = person(Role.CLIENT_SUPERVISOR, client);
        Browser admin = logIn(person(Role.CLIENT_ADMIN, client));
        long opened = version(user);
        logIn(user);
        assertThat(column(user.getId(), "last_login_at")).isNotNull();
        admin.write(HttpMethod.PUT, "/users/" + user.getId(), change(opened, "New Name", Role.CLIENT_SUPERVISOR, null, null)).andExpect(status().isOk());
    }

    /** For example: a supervisor is turned off, and at the same moment one of the reporters is locked after wrong passwords. */
    @Test
    void aChangeAtTheSameMomentIsNotWrittenBack() {
        AppUser user = person(Role.ROOT_USER, client());
        save(data -> {
            AppUser read = em.find(AppUser.class, user.getId());
            CompletableFuture.runAsync(() -> jdbc.sql("UPDATE app_user SET status = 'DEACTIVATED', failed_logins = 4 WHERE id = ?").param(user.getId()).update()).join();
            read.setDepartment("Accounts");
            return null;
        });
        assertThat(column(user.getId(), "department")).isEqualTo("Accounts");
        assertThat(column(user.getId(), "status")).isEqualTo("DEACTIVATED");
        assertThat(column(user.getId(), "failed_logins")).isEqualTo("4");
    }

    @Test
    void aPersonIsChangedAndTheHistoryKeepsOldAndNew() throws Exception {
        Client client = client();
        AppUser user = person(Role.CLIENT_SUPERVISOR, client);
        AppUser backup = person(Role.CLIENT_SUPERVISOR, client);
        AppUser me = person(Role.CLIENT_ADMIN, client);
        Browser admin = logIn(me);

        admin.write(HttpMethod.PUT, "/users/" + user.getId(), change(version(user), "New Name", Role.CLIENT_SUPERVISOR, null, backup.getId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("New Name")).andExpect(jsonPath("$.backupName").value(backup.getFullName()));
        admin.write(HttpMethod.PUT, "/users/" + user.getId(), change(0, "Late", Role.CLIENT_SUPERVISOR, null, null))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_DATA"));

        JsonNode detail = json.readTree(jdbc.sql("SELECT detail FROM audit_log WHERE action = 'USER_CHANGED' AND entity_id = ? AND actor_id = ?")
                .params(user.getId().toString(), me.getId()).query(String.class).single());
        assertThat(detail.at("/name/old").asString()).isEqualTo(user.getFullName());
        assertThat(detail.at("/name/new").asString()).isEqualTo("New Name");
        assertThat(detail.has("phone")).isFalse();
    }

    /** The leave is in another table, but an old form must still be refused. */
    @Test
    void newLeaveDaysAreInTheHistoryAndNotLostByAnOldForm() throws Exception {
        AppUser user = person(Role.PROJECT_MANAGER, null);
        Browser admin = logIn(person(Role.DATASOFT_ADMIN, null));
        String path = "/users/" + user.getId();
        String withLeave = change(0, "New Name", Role.PROJECT_MANAGER, null, null).replaceFirst("}$",
                ",\"leave\":[{\"startDate\":\"2027-01-10\",\"endDate\":\"2027-01-15\"}]}");
        long old = version(user);
        logIn(user).write(HttpMethod.PUT, path + "/leave", "{\"periods\":[{\"startDate\":\"2027-01-20\",\"endDate\":\"2027-01-21\"}]}").andExpect(status().isNoContent());
        assertThat(version(user)).isGreaterThan(old);
        admin.write(HttpMethod.PUT, path, withLeave).andExpect(status().isConflict());

        admin.write(HttpMethod.PUT, path, withLeave.replace(":0,", ":" + version(user) + ",")).andExpect(status().isOk())
                .andExpect(jsonPath("$.leave[0].endDate").value("2027-01-15")).andExpect(jsonPath("$.version").value((int) version(user)));
        // Without leave in the request, it stays.
        admin.write(HttpMethod.PUT, path, change(version(user), "Other Name", Role.PROJECT_MANAGER, null, null)).andExpect(jsonPath("$.leave.length()").value(1));
        assertThat(jdbc.sql("SELECT detail FROM audit_log WHERE action = 'USER_CHANGED' AND entity_id = ? ORDER BY id").param(user.getId().toString())
                .query(String.class).list()).anySatisfy(detail -> assertThat(detail).contains("2027-01-20 to 2027-01-21", "2027-01-10 to 2027-01-15"));
    }

    @Test
    void aRoleChangesOnlyWithoutOpenWork() throws Exception {
        Ticket ticket = save(data -> data.ticket());
        AppUser pm = person(Role.PROJECT_MANAGER, null);
        jdbc.sql("UPDATE ticket SET pm_id = ? WHERE id = ?").params(pm.getId(), ticket.getId()).update();
        AppUser leader = person(Role.PROJECT_MANAGER, null);
        jdbc.sql("INSERT INTO project_team (client_id, name, pm_id) VALUES (?, 'T', ?)").params(ticket.getClient().getId(), leader.getId()).update();
        AppUser free = person(Role.PROJECT_MANAGER, null);
        Browser admin = logIn(person(Role.DATASOFT_ADMIN, null));
        for (AppUser busy : List.of(pm, leader)) {
            admin.write(HttpMethod.PUT, "/users/" + busy.getId(), change(version(busy), "X", Role.DEVELOPER, null, null)).andExpect(status().is(422));
        }
        admin.write(HttpMethod.PUT, "/users/" + free.getId(), change(version(free), "X", Role.OVERALL_ADMIN, null, null)).andExpect(status().isForbidden());
        admin.write(HttpMethod.PUT, "/users/" + free.getId(), change(version(free), "X", Role.CLIENT_ADMIN, null, null)).andExpect(status().isForbidden());
        admin.write(HttpMethod.PUT, "/users/" + free.getId(), change(version(free), "X", Role.DEVELOPER, null, null)).andExpect(status().isOk());

        Browser overall = logIn(person(Role.OVERALL_ADMIN, null));
        overall.write(HttpMethod.PUT, "/users/" + free.getId(), change(version(free), "X", Role.CLIENT_ADMIN, null, null)).andExpect(status().is(422));
        // A company together with a Datasoft role is a mistake, not a new Datasoft person.
        overall.post("/users", newUser(email(), Role.ISSUE_ANALYZER, ticket.getClient().getId(), null)).andExpect(status().is(422));
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"INTERNAL_SOLVER", "ISSUE_ANALYZER", "PROJECT_MANAGER", "DATASOFT_ADMIN"})
    void openTicketsOfEveryRoleAreHandedOver(Role role) throws Exception {
        Ticket ticket = save(data -> data.ticket());
        Client client = role.side() == Side.CLIENT ? ticket.getClient() : null;
        AppUser old = person(role, client);
        AppUser next = person(role, client);
        String column = switch (role) {
            case INTERNAL_SOLVER -> "internal_solver_id";
            case ISSUE_ANALYZER -> "analyzer_id";
            case PROJECT_MANAGER -> "pm_id";
            default -> "general_admin_id";
        };
        jdbc.sql("UPDATE ticket SET " + column + " = ? WHERE id = ?").params(old.getId(), ticket.getId()).update();
        logIn(person(Role.OVERALL_ADMIN, null)).post("/users/" + old.getId() + "/deactivate", "{\"takeOverUserId\":" + next.getId() + "}").andExpect(status().isNoContent());
        assertThat(jdbc.sql("SELECT " + column + " FROM ticket WHERE id = ?").param(ticket.getId()).query(Long.class).single()).isEqualTo(next.getId());
        assertThat(jdbc.sql("SELECT visibility FROM ticket_event WHERE ticket_id = ?").param(ticket.getId()).query(String.class).list())
                .containsExactly(role.side() == Side.CLIENT ? "CLIENT" : "DATASOFT");
    }

    @Test
    void aRootUserIsTurnedOnOnlyWithARealSupervisor() throws Exception {
        Client client = client();
        AppUser boss = person(Role.CLIENT_SUPERVISOR, client);
        AppUser user = person(Role.ROOT_USER, client);
        jdbc.sql("UPDATE app_user SET supervisor_id = ?, status = 'DEACTIVATED' WHERE id = ?").params(boss.getId(), user.getId()).update();
        jdbc.sql("UPDATE app_user SET role = 'INTERNAL_SOLVER' WHERE id = ?").param(boss.getId()).update();
        logIn(person(Role.CLIENT_ADMIN, client)).post("/users/" + user.getId() + "/activate", null).andExpect(status().is(422));
    }

    @Test
    void nobodyChangesTheirOwnRoleOrTurnsThemselvesOff() throws Exception {
        AppUser me = person(Role.CLIENT_ADMIN, client());
        Browser admin = logIn(me);
        admin.write(HttpMethod.PUT, "/users/" + me.getId(), change(version(me), "Me", Role.CLIENT_SUPERVISOR, null, null)).andExpect(status().is(422));
        admin.post("/users/" + me.getId() + "/deactivate", "{}").andExpect(status().is(422));
        admin.get("/users").andExpect(jsonPath("$.items[0].mayTurnOff").value(false));
    }

    @Test
    void aRootUserNeedsASupervisorAndABackupHasTheSameRole() throws Exception {
        Client client = client();
        AppUser solver = person(Role.INTERNAL_SOLVER, client);
        AppUser supervisor = person(Role.CLIENT_SUPERVISOR, client);
        Browser admin = logIn(person(Role.CLIENT_ADMIN, client));
        admin.post("/users", newUser(email(), Role.ROOT_USER, null, null)).andExpect(status().is(422));
        admin.post("/users", newUser(email(), Role.ROOT_USER, null, solver.getId())).andExpect(status().is(422));
        admin.post("/users", newUser(email(), Role.ROOT_USER, null, supervisor.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.supervisorName").value(supervisor.getFullName()));
        for (AppUser wrong : List.of(solver, supervisor)) {
            admin.write(HttpMethod.PUT, "/users/" + supervisor.getId() + "/backup", "{\"backupUserId\":" + wrong.getId() + "}").andExpect(status().is(422));
        }
        admin.post("/users", newUser(supervisor.getEmail().toUpperCase(), Role.INTERNAL_SOLVER, null, null)).andExpect(status().is(422));
    }

    // ---- turning off

    @Test
    void theLastOverallAdministratorStaysAlsoWithTwoRequestsAtTheSameMoment() throws Exception {
        for (int round = 0; round < 3; round++) {
            jdbc.sql("UPDATE app_user SET status = 'DEACTIVATED' WHERE role = 'OVERALL_ADMIN'").update();
            CurrentUser one = currentUsers.load(person(Role.OVERALL_ADMIN, null).getId()).orElseThrow();
            CurrentUser two = currentUsers.load(person(Role.OVERALL_ADMIN, null).getId()).orElseThrow();
            List<Callable<Boolean>> both = List.of(() -> turnOff(one, two.id()), () -> turnOff(two, one.id()));
            try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
                int done = 0;
                for (Future<Boolean> result : threads.invokeAll(both)) {
                    done += result.get() ? 1 : 0;
                }
                assertThat(done).isEqualTo(1);
            }
            assertThat(jdbc.sql("SELECT COUNT(*) FROM app_user WHERE role = 'OVERALL_ADMIN' AND status = 'ACTIVE'").query(Integer.class).single()).isEqualTo(1);
        }
    }

    private boolean turnOff(CurrentUser me, long id) {
        try {
            admin.deactivate(me, id, null);
            return true;
        } catch (ApiException e) {
            assertThat(e).hasMessageContaining("last Overall Administrator");
            return false;
        }
    }

    @Test
    void theAccountIsClosedAtOnceAndCanBeOpenedAgain() throws Exception {
        Client client = client();
        AppUser user = person(Role.INTERNAL_SOLVER, client);
        Browser open = logIn(user);
        Browser admin = logIn(person(Role.CLIENT_ADMIN, client));

        admin.post("/users/" + user.getId() + "/deactivate", "{}").andExpect(status().isNoContent());
        open.get("/auth/me").andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM SPRING_SESSION WHERE PRINCIPAL_NAME = ?").param(user.getId().toString()).query(Integer.class).single()).isZero();

        admin.post("/users/" + user.getId() + "/activate", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        logIn(user).get("/auth/me").andExpect(status().isOk());

        AppUser invited = save(data -> data.user(Role.INTERNAL_SOLVER, client));
        admin.post("/users/" + invited.getId() + "/resend-invite", null).andExpect(status().isNoContent());
        String old = linkTokenFor(invited.getEmail());
        admin.post("/users/" + invited.getId() + "/deactivate", "{}").andExpect(status().isNoContent());
        admin.post("/users/" + invited.getId() + "/activate", null).andExpect(jsonPath("$.status").value("INVITED"));
        assertThat(linkTokenFor(invited.getEmail())).isNotEqualTo(old);
        new Browser().get("/auth/tokens/" + old).andExpect(jsonPath("$.usable").value(false));
    }

    @Test
    void openTicketsAndRootUsersGoToSomeoneWithTheSameRole() throws Exception {
        Ticket ticket = save(data -> data.ticket());
        Client client = ticket.getClient();
        AppUser old = ticket.getSupervisor();
        AppUser reporter = ticket.getReporter();
        jdbc.sql("UPDATE app_user SET supervisor_id = ? WHERE id = ?").params(old.getId(), reporter.getId()).update();
        AppUser next = person(Role.CLIENT_SUPERVISOR, client);
        AppUser wrong = person(Role.INTERNAL_SOLVER, client);
        Browser admin = logIn(person(Role.CLIENT_ADMIN, client));

        admin.get("/users/" + old.getId() + "/deactivation-check").andExpect(jsonPath("$.openTickets").value(1))
                .andExpect(jsonPath("$.rootUsers").value(1)).andExpect(jsonPath("$.takeOverNeeded").value(true))
                .andExpect(jsonPath("$.tickets[0].title").value(ticket.getTitle()))
                .andExpect(jsonPath("$.possibleTakeOver[*].id").value(org.hamcrest.Matchers.contains(next.getId().intValue())));
        String path = "/users/" + old.getId() + "/deactivate";
        admin.post(path, "{}").andExpect(status().is(422));
        admin.post(path, "{\"takeOverUserId\":" + wrong.getId() + "}").andExpect(status().is(422));
        assertThat(column(old.getId(), "status")).isNotEqualTo("DEACTIVATED");

        admin.post(path, "{\"takeOverUserId\":" + next.getId() + "}").andExpect(status().isNoContent());
        assertThat(jdbc.sql("SELECT supervisor_id FROM ticket WHERE id = ?").param(ticket.getId()).query(Long.class).single()).isEqualTo(next.getId());
        assertThat(column(reporter.getId(), "supervisor_id")).isEqualTo(next.getId().toString());
        assertThat(jdbc.sql("SELECT CONCAT(action, ' ', visibility, ' ', to_status) FROM ticket_event WHERE ticket_id = ?").param(ticket.getId())
                .query(String.class).list()).containsExactly("REASSIGN_SUPERVISOR CLIENT NEW");
    }

    @Test
    void forADeveloperThereIsOnlyTheNumberOfTicketsAndNoTitle() throws Exception {
        AppUser developer = person(Role.DEVELOPER, null);
        AppUser pm = person(Role.PROJECT_MANAGER, null);
        Ticket ticket = save(data -> {
            Ticket made = data.ticket();
            made.setPm(em.getReference(AppUser.class, pm.getId()));
            TicketAssignment work = new TicketAssignment();
            work.setTicket(made);
            work.setDeveloper(em.getReference(AppUser.class, developer.getId()));
            work.setAssignedBy(made.getPm());
            work.setAssignedAt(Instant.parse("2026-12-30T04:00:00Z"));
            em.persist(work);
            return made;
        });
        Browser admin = logIn(person(Role.DATASOFT_ADMIN, null));

        admin.get("/users/" + developer.getId() + "/deactivation-check").andExpect(status().isOk())
                .andExpect(jsonPath("$.openTickets").value(1)).andExpect(jsonPath("$.takeOverNeeded").value(false))
                .andExpect(jsonPath("$.byPm[0].pmName").value(pm.getFullName())).andExpect(jsonPath("$.byPm[0].openTickets").value(1))
                .andExpect(jsonPath("$.tickets").isEmpty())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(ticket.getTitle()))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(ticket.getTicketNo()))));
        admin.post("/users/" + developer.getId() + "/deactivate", "{}").andExpect(status().isNoContent()).andExpect(content().string(""));
    }

    // ---- leave and backup

    @Test
    void theBackupActsFromTheFirstToTheLastLeaveDay() throws Exception {
        AppUser away = person(Role.PROJECT_MANAGER, null);
        AppUser backup = person(Role.PROJECT_MANAGER, null);
        LocalDate first = backups.today().plusDays(2);
        Browser browser = logIn(away);
        // Everyone may do this for themselves.
        browser.write(HttpMethod.PUT, "/users/" + away.getId() + "/backup", "{\"backupUserId\":" + backup.getId() + "}").andExpect(status().isNoContent())
                // The name could be a developer.
                .andExpect(content().string(""));
        browser.write(HttpMethod.PUT, "/users/" + away.getId() + "/leave",
                "{\"periods\":[{\"startDate\":\"%s\",\"endDate\":\"%s\"}]}".formatted(first, first.plusDays(1))).andExpect(status().isNoContent());
        browser.write(HttpMethod.PUT, "/users/" + backup.getId() + "/leave", "{\"periods\":[]}").andExpect(status().isForbidden());

        // The test clock starts at 10:00 in Dhaka. The day changes at midnight there, not in UTC.
        assertThat(backups.actingIds(backup.getId())).containsExactly(backup.getId());
        clock.forward(Duration.ofHours(37).plusMinutes(59));
        assertThat(backups.actingIds(backup.getId())).containsExactly(backup.getId());
        clock.forward(Duration.ofMinutes(1));
        assertThat(backups.actingIds(backup.getId())).containsExactlyInAnyOrder(away.getId(), backup.getId());
        assertThat(backups.actingIds(away.getId())).containsExactly(away.getId());
        clock.forward(Duration.ofHours(47).plusMinutes(59));
        assertThat(backups.actingIds(backup.getId())).contains(away.getId());
        clock.forward(Duration.ofMinutes(1));
        assertThat(backups.actingIds(backup.getId())).containsExactly(backup.getId());
    }

    @Test
    void wrongLeaveDaysAreRefused() throws Exception {
        AppUser me = person(Role.ISSUE_ANALYZER, null);
        Browser browser = logIn(me);
        for (String periods : List.of("{\"startDate\":\"2027-02-10\",\"endDate\":\"2027-02-09\"}",
                "{\"startDate\":\"2027-02-10\",\"endDate\":\"2027-02-12\"},{\"startDate\":\"2027-02-12\",\"endDate\":\"2027-02-14\"}")) {
            browser.write(HttpMethod.PUT, "/users/" + me.getId() + "/leave", "{\"periods\":[" + periods + "]}").andExpect(status().is(422));
        }
    }
}
