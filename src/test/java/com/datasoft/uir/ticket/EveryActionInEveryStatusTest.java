package com.datasoft.uir.ticket;

import static org.assertj.core.api.Assertions.assertThat;

import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tries every action in every status, with every person, and compares with the tables 5.2 and 5.3. The table here is written
 * again from the plan on purpose: it must not come from the code. Later phases add their lines.
 */
class EveryActionInEveryStatusTest extends TicketFlow {

    /** INSIDE: never sent. BACK: sent and returned. DATASOFT: with the Analyzer. PM: a PM and a developer have it. GENERAL: without coding. */
    private enum Place {
        INSIDE,
        BACK,
        DATASOFT,
        PM,
        GENERAL
    }

    private record Line(Role who, Set<TicketStatus> from, String body, Place place) {

        Line(Role who, Set<TicketStatus> from, String body) {
            this(who, from, body, Place.INSIDE);
        }
    }

    private final Map<TicketAction, Line> plan = new EnumMap<>(TicketAction.class);
    private final Map<Role, Browser> browsers = new LinkedHashMap<>();
    private final Map<Role, String> emails = new EnumMap<>(Role.class);
    private final AtomicInteger number = new AtomicInteger();

    @BeforeEach
    void company() throws Exception {
        newCompany();
        linkDatasoft();
        for (AppUser user : List.of(reporter, supervisor, solver, clientAdmin, analyzer, pm, developer, datasoftAdmin, person(Role.OVERALL_ADMIN, null))) {
            browsers.put(user.getRole(), logIn(user));
            emails.put(user.getRole(), user.getEmail());
        }
        AppUser otherSupervisor = person(Role.CLIENT_SUPERVISOR, client);
        Set<TicketStatus> review = EnumSet.of(TicketStatus.IN_REVIEW);
        Set<TicketStatus> work = EnumSet.of(TicketStatus.WITH_INTERNAL_SOLVER, TicketStatus.ON_HOLD);
        plan.put(TicketAction.START_REVIEW, new Line(Role.CLIENT_SUPERVISOR, EnumSet.of(TicketStatus.NEW), ""));
        plan.put(TicketAction.ASK_REPORTER, new Line(Role.CLIENT_SUPERVISOR, review, ",\"question\":\"Which browser?\""));
        plan.put(TicketAction.ANSWER_REPORTER, new Line(Role.ROOT_USER, review, ",\"answer\":\"Edge\""));
        plan.put(TicketAction.SOLVE_MYSELF, new Line(Role.CLIENT_SUPERVISOR, review, ",\"priority\":\"HIGH\""));
        plan.put(TicketAction.ASSIGN_SOLVER, new Line(Role.CLIENT_SUPERVISOR, review, ",\"priority\":\"HIGH\",\"solverId\":" + solver.getId()));
        plan.put(TicketAction.REJECT, new Line(Role.CLIENT_SUPERVISOR, review, ",\"reason\":\"No problem\""));
        plan.put(TicketAction.START_INSIDE, new Line(Role.INTERNAL_SOLVER, EnumSet.of(TicketStatus.WITH_INTERNAL_SOLVER), ""));
        plan.put(TicketAction.HOLD_INSIDE, new Line(Role.INTERNAL_SOLVER, EnumSet.of(TicketStatus.WITH_INTERNAL_SOLVER), ",\"reason\":\"No part\""));
        plan.put(TicketAction.RESUME_INSIDE, new Line(Role.INTERNAL_SOLVER, EnumSet.of(TicketStatus.ON_HOLD), ""));
        plan.put(TicketAction.SOLVE_INSIDE, new Line(Role.INTERNAL_SOLVER, work, ",\"solutionNote\":\"New cable\""));
        plan.put(TicketAction.SEND_BACK, new Line(Role.INTERNAL_SOLVER, work, ",\"note\":\"Tried a new cable\""));
        plan.put(TicketAction.REASSIGN_SUPERVISOR, new Line(Role.CLIENT_ADMIN, EnumSet.complementOf(EnumSet.of(TicketStatus.CLOSED)),
                ",\"supervisorId\":" + otherSupervisor.getId()));
        // 5.6
        Set<TicketStatus> solved = EnumSet.of(TicketStatus.SOLVED);
        Set<TicketStatus> closed = EnumSet.of(TicketStatus.CLOSED);
        plan.put(TicketAction.FEEDBACK_WORKS, new Line(Role.ROOT_USER, solved, ""));
        plan.put(TicketAction.FEEDBACK_NOT_WORKING, new Line(Role.ROOT_USER, solved, ",\"reason\":\"Same\""));
        plan.put(TicketAction.CONFIRM_CLOSE, new Line(Role.CLIENT_SUPERVISOR, solved, ""));
        plan.put(TicketAction.REOPEN, new Line(Role.ROOT_USER, closed, ",\"reason\":\"Again\""));
        plan.put(TicketAction.RATE, new Line(Role.ROOT_USER, closed, ",\"stars\":4"));
        // 5.3, and the actions of 5.2 that need Datasoft
        Set<TicketStatus> arrived = EnumSet.of(TicketStatus.WITH_DATASOFT);
        plan.put(TicketAction.SEND_TO_DATASOFT, new Line(Role.CLIENT_SUPERVISOR, review, ",\"productId\":" + product.getId()));
        plan.put(TicketAction.ANSWER_CLIENT, new Line(Role.CLIENT_SUPERVISOR, EnumSet.of(TicketStatus.WAITING_FOR_CLIENT), ",\"answer\":\"Here\"", Place.DATASOFT));
        plan.put(TicketAction.ACCEPT_RETURN, new Line(Role.CLIENT_SUPERVISOR, EnumSet.of(TicketStatus.RETURNED), "", Place.BACK));
        plan.put(TicketAction.DISAGREE, new Line(Role.CLIENT_SUPERVISOR, EnumSet.of(TicketStatus.RETURNED),
                ",\"reason\":\"No\",\"stopsOurBusiness\":false,\"fileIds\":[FILE]", Place.BACK));
        plan.put(TicketAction.ROUTE_TO_PM, new Line(Role.ISSUE_ANALYZER, arrived, ",\"teamId\":" + team + ",\"pmId\":" + pm.getId(), Place.DATASOFT));
        plan.put(TicketAction.ROUTE_TO_GENERAL, new Line(Role.ISSUE_ANALYZER, arrived, ",\"datasoftAdminId\":" + datasoftAdmin.getId(), Place.DATASOFT));
        plan.put(TicketAction.ASK_CLIENT, new Line(Role.ISSUE_ANALYZER,
                EnumSet.of(TicketStatus.WITH_DATASOFT, TicketStatus.PLANNED, TicketStatus.IN_PROGRESS, TicketStatus.ON_HOLD), ",\"question\":\"When?\"", Place.DATASOFT));
        plan.put(TicketAction.RETURN, new Line(Role.ISSUE_ANALYZER, arrived, ",\"reason\":\"Not ours\",\"fileIds\":[FILE]", Place.DATASOFT));
        plan.put(TicketAction.PLAN, new Line(Role.PROJECT_MANAGER, arrived, ",\"priority\":\"HIGH\",\"developerIds\":[" + developer.getId() + "]", Place.PM));
        // The work itself (phase 6)
        AppUser otherAnalyzer = person(Role.ISSUE_ANALYZER, null);
        AppUser otherPm = person(Role.PROJECT_MANAGER, null);
        AppUser otherDeveloper = person(Role.DEVELOPER, null);
        jdbc.sql("INSERT INTO client_analyzer (client_id, analyzer_id, is_primary) VALUES (?, ?, FALSE)").params(client.getId(), otherAnalyzer.getId()).update();
        jdbc.sql("INSERT INTO project_team (client_id, name, pm_id) VALUES (?, 'Other team', ?)").params(client.getId(), otherPm.getId()).update();
        jdbc.sql("INSERT INTO team_member (team_id, developer_id) VALUES (?, ?)").params(team, otherDeveloper.getId()).update();
        Set<TicketStatus> open = EnumSet.of(TicketStatus.PLANNED, TicketStatus.IN_PROGRESS, TicketStatus.ON_HOLD);
        Set<TicketStatus> notClosed = EnumSet.complementOf(EnumSet.of(TicketStatus.CLOSED));
        plan.put(TicketAction.PM_SEND_BACK, new Line(Role.PROJECT_MANAGER,
                EnumSet.of(TicketStatus.WITH_DATASOFT, TicketStatus.PLANNED, TicketStatus.IN_PROGRESS, TicketStatus.ON_HOLD), ",\"note\":\"Not ours\"", Place.PM));
        plan.put(TicketAction.CHANGE_ASSIGNEES, new Line(Role.PROJECT_MANAGER, open, ",\"developerIds\":[" + otherDeveloper.getId() + "]", Place.PM));
        plan.put(TicketAction.CHANGE_DEADLINE, new Line(Role.PROJECT_MANAGER, open, ",\"dueAt\":\"2027-01-05T09:00:00Z\",\"reason\":\"Tests\"", Place.PM));
        plan.put(TicketAction.SET_WORK_STATUS, new Line(Role.DEVELOPER, open, ",\"workStatus\":\"WORKING\"", Place.PM));
        plan.put(TicketAction.ASK_PM_FOR_HELP, new Line(Role.DEVELOPER, open, ",\"text\":\"Help\"", Place.PM));
        plan.put(TicketAction.APPROVE_FIX, new Line(Role.PROJECT_MANAGER, EnumSet.of(TicketStatus.IN_PROGRESS), ",\"publicNote\":\"Works\"", Place.PM));
        plan.put(TicketAction.REJECT_FIX, new Line(Role.PROJECT_MANAGER, EnumSet.of(TicketStatus.IN_PROGRESS),
                ",\"note\":\"Again\",\"developerIds\":[" + developer.getId() + "]", Place.PM));
        plan.put(TicketAction.START_GENERAL, new Line(Role.DATASOFT_ADMIN, EnumSet.of(TicketStatus.PLANNED, TicketStatus.ON_HOLD), "", Place.GENERAL));
        plan.put(TicketAction.HOLD_GENERAL, new Line(Role.DATASOFT_ADMIN, EnumSet.of(TicketStatus.IN_PROGRESS), ",\"reason\":\"OTHER\"", Place.GENERAL));
        plan.put(TicketAction.SOLVE_GENERAL, new Line(Role.DATASOFT_ADMIN, open, ",\"publicNote\":\"Open again\"", Place.GENERAL));
        plan.put(TicketAction.GENERAL_NEEDS_CODING, new Line(Role.DATASOFT_ADMIN, open, ",\"note\":\"A bug\"", Place.GENERAL));
        plan.put(TicketAction.REASSIGN_ANALYZER, new Line(Role.DATASOFT_ADMIN, notClosed, ",\"analyzerId\":" + otherAnalyzer.getId(), Place.PM));
        plan.put(TicketAction.REASSIGN_PM, new Line(Role.DATASOFT_ADMIN, notClosed, ",\"pmId\":" + otherPm.getId(), Place.PM));
        // Only the Overall Administrator.
        plan.put(TicketAction.ADMIN_SET_STATUS, new Line(Role.OVERALL_ADMIN, notClosed, ",\"holder\":\"ISSUE_ANALYZER\"", Place.INSIDE));
    }

    private void place(String ticketNo, Line line, TicketAction action, TicketStatus status) {
        if (line.place() == Place.INSIDE) {
            return;
        }
        boolean withPm = line.place() == Place.PM;
        jdbc.sql("UPDATE ticket SET sent_to_datasoft_at = submitted_at, internal_solver_id = NULL, analyzer_id = ?, route = ?, status_before_wait = 'WITH_DATASOFT', pm_id = ?, team_id = ?, general_admin_id = ?, pm_check_pending = ? WHERE ticket_no = ?")
                .params(analyzer.getId(), line.place() == Place.BACK ? "INTERNAL" : line.place() == Place.GENERAL ? "DATASOFT_GENERAL" : "DATASOFT_DEV", withPm ? pm.getId() : null,
                        withPm ? team : null, line.place() == Place.GENERAL ? datasoftAdmin.getId() : null,
                        action == TicketAction.APPROVE_FIX || action == TicketAction.REJECT_FIX, ticketNo).update();
        if (withPm) {
            jdbc.sql("INSERT INTO ticket_assignment (ticket_id, developer_id, assigned_by, assigned_at) SELECT id, ?, ?, submitted_at FROM ticket WHERE ticket_no = ?")
                    .params(developer.getId(), pm.getId(), ticketNo).update();
        }
        jdbc.sql("INSERT INTO ticket_return (ticket_id, reason, returned_by, returned_at) SELECT id, 'R', ?, submitted_at FROM ticket WHERE ticket_no = ?")
                .params(analyzer.getId(), ticketNo).update();
        if (status == TicketStatus.WAITING_FOR_CLIENT) {
            jdbc.sql("INSERT INTO ticket_info_request (ticket_id, kind, question, asked_by, asked_at) SELECT id, 'CLIENT', 'Q', ?, submitted_at FROM ticket WHERE ticket_no = ?")
                    .params(analyzer.getId(), ticketNo).update();
        }
    }

    /** 4.3 for these tickets. */
    private static boolean sees(Role role, Line line) {
        return switch (role) {
            case ROOT_USER, CLIENT_SUPERVISOR, CLIENT_ADMIN, OVERALL_ADMIN -> true;
            case INTERNAL_SOLVER -> line.place() == Place.INSIDE;
            case ISSUE_ANALYZER, DATASOFT_ADMIN -> line.place() != Place.INSIDE;
            case PROJECT_MANAGER, DEVELOPER -> line.place() == Place.PM;
        };
    }

    /** A ticket that the solver has already, in the given status. */
    private String ticketIn(TicketStatus status, boolean withQuestion) {
        String ticketNo = "TABLE-" + client.getId() + "-" + number.incrementAndGet();
        jdbc.sql("""
                INSERT INTO ticket (ticket_no, client_id, client_product_id, title, description, reported_urgency, status, route, reporter_id, supervisor_id,
                                    internal_solver_id, submitted_at, waiting_since, closed_at, close_reason)
                VALUES (?, ?, ?, 'T', 'D', 'HIGH', ?, 'INTERNAL', ?, ?, ?, '2026-12-30 03:00:00', '2026-12-30 03:00:00', IF(? = 'CLOSED', '2026-12-30 03:00:00', NULL),
                        IF(? = 'CLOSED', 'CONFIRMED', NULL))""")
                .params(ticketNo, client.getId(), product.getId(), status.name(), reporter.getId(), supervisor.getId(), solver.getId(), status.name(),
                        status.name()).update();
        if (withQuestion) {
            jdbc.sql("INSERT INTO ticket_info_request (ticket_id, kind, question, asked_by, asked_at) SELECT id, 'REPORTER', 'Q', ?, '2026-12-30 03:00:00' FROM ticket WHERE ticket_no = ?")
                    .params(supervisor.getId(), ticketNo).update();
        }
        return ticketNo;
    }

    @Test
    void onlyTheRightPersonInTheRightStatusCanDoIt() throws Exception {
        // A refused action must change nothing, so all who are refused share one ticket.
        Map<String, String> shared = new ConcurrentHashMap<>();
        List<String> wrong = Collections.synchronizedList(new ArrayList<>());
        for (Map.Entry<TicketAction, Line> entry : plan.entrySet()) {
            for (TicketStatus status : TicketStatus.values()) {
                shared.put(entry.getKey() + " in " + status, ticketFor(entry.getKey(), entry.getValue(), status));
            }
        }
        together(browsers.keySet().stream().<Work>map(role -> () -> {
            for (Map.Entry<TicketAction, Line> entry : plan.entrySet()) {
                for (TicketStatus status : TicketStatus.values()) {
                    TicketAction action = entry.getKey();
                    Line line = entry.getValue();
                    boolean mayDo = isFor(role, action, line) || role == Role.OVERALL_ADMIN;
                    int expected = !sees(role, line) ? 404 : !mayDo ? 403 : line.from().contains(status) ? 200 : 409;
                    int found = ask(role, expected == 200 ? ticketFor(action, line, status) : shared.get(action + " in " + status), action, line);
                    if (found != expected) {
                        wrong.add(action + " in " + status + " by " + role + ": " + found + ", not " + expected);
                    }
                }
            }
        }).toList());
        for (Map.Entry<String, String> one : shared.entrySet()) {
            String status = one.getKey().substring(one.getKey().lastIndexOf(' ') + 1);
            if (!column(one.getValue(), "CONCAT(status, version)").equals(status + "0")) {
                wrong.add(one.getKey() + " was refused, but changed the ticket");
            }
        }
        assertThat(wrong).isEmpty();
    }

    private String ticketFor(TicketAction action, Line line, TicketStatus status) {
        String ticketNo = ticketIn(status, action == TicketAction.ANSWER_REPORTER);
        place(ticketNo, line, action, status);
        return ticketNo;
    }

    private int ask(Role role, String ticketNo, TicketAction action, Line line) throws Exception {
        String path = "/tickets/" + ticketNo + "/actions/" + action.name().toLowerCase(Locale.ROOT).replace('_', '-');
        // The request of ADMIN_SET_STATUS always has a reason. Without it, the answer would be 400 for everyone.
        String reason = role == Role.OVERALL_ADMIN || action == TicketAction.ADMIN_SET_STATUS ? ",\"adminReason\":\"Test\"" : "";
        String body = line.body().contains("FILE") ? line.body().replace("FILE", String.valueOf(proof(role))) : line.body();
        return browsers.get(role).post(path, "{\"expectedVersion\":0" + body + reason + "}").andReturn().getResponse().getStatus();
    }

    /** A file that is not used yet. Without the upload, because the limit of 50 waiting files is not the subject here. */
    private long proof(Role role) {
        long owner = jdbc.sql("SELECT id FROM app_user WHERE email = ?").param(emails.get(role)).query(Long.class).single();
        String key = UUID.randomUUID().toString();
        jdbc.sql("INSERT INTO attachment (storage_key, original_name, content_type, size_bytes, sha256, uploaded_by, uploaded_at) VALUES (?, 'a.txt', 'text/plain', 1, ?, ?, '2026-01-01')")
                .params(key, "0".repeat(64), owner).update();
        return jdbc.sql("SELECT id FROM attachment WHERE storage_key = ?").param(key).query(Long.class).single();
    }

    /** The buttons on the page and the check of the server are the same table. */
    @Test
    void thePageGetsOnlyTheButtonsThatWork() throws Exception {
        for (TicketStatus status : TicketStatus.values()) {
            for (boolean withQuestion : new boolean[] {false, true}) {
                String ticketNo = ticketIn(status, withQuestion);
                // Only the tickets inside the company. The buttons of Datasoft are in DisputeTest.
                for (Role role : List.of(Role.ROOT_USER, Role.CLIENT_SUPERVISOR, Role.INTERNAL_SOLVER, Role.CLIENT_ADMIN, Role.OVERALL_ADMIN)) {
                    List<String> expected = plan.entrySet().stream().filter(line -> line.getValue().place() == Place.INSIDE || line.getValue().place() == Place.BACK)
                            .filter(line -> (isFor(role, line.getKey(), line.getValue()) || role == Role.OVERALL_ADMIN) && line.getValue().from().contains(status))
                            .map(line -> line.getKey().name())
                            .filter(action -> !action.equals(withQuestion ? "ASK_REPORTER" : "ANSWER_REPORTER")).toList();
                    List<String> found = new ArrayList<>();
                    JsonNode view = ticket(browsers.get(role), ticketNo);
                    view.path("availableActions").forEach(action -> found.add(action.asString()));
                    found.remove("ADD_NOTE");
                    assertThat(found).as(status + " for " + role + (withQuestion ? " with an open question" : "")).containsExactlyInAnyOrderElementsOf(expected);
                }
            }
        }
    }

    /** The same for the tickets that Datasoft has. */
    @Test
    void thePageOfDatasoftGetsOnlyTheButtonsThatWork() throws Exception {
        for (Place place : List.of(Place.DATASOFT, Place.PM, Place.GENERAL)) {
            Line example = new Line(Role.PROJECT_MANAGER, EnumSet.noneOf(TicketStatus.class), "", place);
            for (TicketStatus status : TicketStatus.values()) {
                for (boolean mustCheck : new boolean[] {false, true}) {
                    String ticketNo = ticketIn(status, false);
                    place(ticketNo, example, mustCheck ? TicketAction.APPROVE_FIX : TicketAction.PLAN, status);
                    for (Role role : browsers.keySet()) {
                        if (!sees(role, example)) {
                            continue;
                        }
                        List<String> expected = plan.entrySet().stream().filter(line -> fits(line.getKey(), line.getValue(), place, mustCheck))
                                .filter(line -> (isFor(role, line.getKey(), line.getValue(), place) || role == Role.OVERALL_ADMIN) && line.getValue().from().contains(status))
                                .map(line -> line.getKey().name()).toList();
                        List<String> found = new ArrayList<>();
                        ticket(browsers.get(role), ticketNo).path("availableActions").forEach(action -> found.add(action.asString()));
                        found.remove("ADD_NOTE");
                        assertThat(found).as(place + " " + status + " for " + role + (mustCheck ? ", the PM must check" : "")).containsExactlyInAnyOrderElementsOf(expected);
                    }
                }
            }
        }
    }

    private static boolean isFor(Role role, TicketAction action, Line line, Place place) {
        return action == TicketAction.CHANGE_DEADLINE && place == Place.GENERAL ? role == Role.DATASOFT_ADMIN : isFor(role, action, line);
    }

    /** Two actions are for the Root User and for the supervisor. */
    private static boolean isFor(Role role, TicketAction action, Line line) {
        boolean forBoth = action == TicketAction.FEEDBACK_NOT_WORKING || action == TicketAction.REOPEN;
        return role == line.who() || (forBoth && role == Role.CLIENT_SUPERVISOR);
    }

    /** Which actions of the plan are for a ticket at this place. */
    private static boolean fits(TicketAction action, Line line, Place place, boolean mustCheck) {
        return switch (action) {
            case REASSIGN_SUPERVISOR, REASSIGN_ANALYZER, ADMIN_SET_STATUS, ASK_CLIENT, ANSWER_CLIENT -> true;
            case FEEDBACK_WORKS, FEEDBACK_NOT_WORKING, CONFIRM_CLOSE, REOPEN, RATE -> true;
            case CHANGE_DEADLINE -> true;
            // Nobody has it yet, so the Analyzer decides.
            case ROUTE_TO_PM, ROUTE_TO_GENERAL, RETURN -> place != Place.PM;
            case APPROVE_FIX, REJECT_FIX -> place == Place.PM && mustCheck;
            default -> line.place() == place;
        };
    }

    /** ON_HOLD is used by both sides. When Datasoft has the ticket, nobody inside may act (5.1). */
    @Test
    void insideActionsNeedTheInsideRoute() throws Exception {
        String ticketNo = ticketIn(TicketStatus.ON_HOLD, false);
        jdbc.sql("UPDATE ticket SET route = 'DATASOFT_DEV' WHERE ticket_no = ?").param(ticketNo).update();
        for (String action : List.of("resume-inside", "solve-inside", "send-back")) {
            browsers.get(Role.INTERNAL_SOLVER).post("/tickets/" + ticketNo + "/actions/" + action, "{\"expectedVersion\":0,\"solutionNote\":\"x\",\"note\":\"x\"}")
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        }
    }

    @Test
    void theOverallAdministratorNeedsAReason() throws Exception {
        String ticketNo = ticketIn(TicketStatus.IN_REVIEW, false);
        Browser admin = browsers.get(Role.OVERALL_ADMIN);
        assertThat(admin.post("/tickets/" + ticketNo + "/actions/reject", "{\"expectedVersion\":0,\"reason\":\"No\"}").andReturn().getResponse().getStatus()).isEqualTo(422);
        assertThat(admin.post("/tickets/" + ticketNo + "/actions/reject", "{\"expectedVersion\":0,\"reason\":\"No\",\"adminReason\":\"Asked by phone\"}")
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.sql("SELECT admin_override FROM ticket_event e JOIN ticket t ON t.id = e.ticket_id WHERE t.ticket_no = ?").param(ticketNo).query(Boolean.class).single()).isTrue();
    }
}
