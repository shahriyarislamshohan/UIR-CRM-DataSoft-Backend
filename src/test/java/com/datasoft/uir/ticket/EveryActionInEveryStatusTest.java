package com.datasoft.uir.ticket;

import static org.assertj.core.api.Assertions.assertThat;

import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tries every action in every status, with every person, and compares with the tables 5.2 and 5.3. The table here is written
 * again from the plan on purpose: it must not come from the code. Later phases add their lines.
 */
class EveryActionInEveryStatusTest extends TicketFlow {

    private record Line(Role who, Set<TicketStatus> from, String body) {
    }

    private final Map<TicketAction, Line> plan = new EnumMap<>(TicketAction.class);
    private final Map<Role, Browser> browsers = new LinkedHashMap<>();
    private int number;

    @BeforeEach
    void company() throws Exception {
        newCompany();
        for (AppUser user : List.of(reporter, supervisor, solver, clientAdmin, person(Role.OVERALL_ADMIN, null))) {
            browsers.put(user.getRole(), logIn(user));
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
    }

    /** A ticket that the solver has already, in the given status. */
    private String ticketIn(TicketStatus status, boolean withQuestion) {
        String ticketNo = "TABLE-" + client.getId() + "-" + ++number;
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
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<TicketAction, Line> entry : plan.entrySet()) {
            for (TicketStatus status : TicketStatus.values()) {
                for (Role role : browsers.keySet()) {
                    String ticketNo = ticketIn(status, entry.getKey() == TicketAction.ANSWER_REPORTER);
                    boolean mayDo = role == entry.getValue().who() || role == Role.OVERALL_ADMIN;
                    boolean fits = entry.getValue().from().contains(status);
                    int expected = !mayDo ? 403 : fits ? 200 : 409;
                    String path = "/tickets/" + ticketNo + "/actions/" + entry.getKey().name().toLowerCase(Locale.ROOT).replace('_', '-');
                    String reason = role == Role.OVERALL_ADMIN ? ",\"adminReason\":\"Test\"" : "";
                    int found = browsers.get(role).post(path, "{\"expectedVersion\":0" + entry.getValue().body() + reason + "}").andReturn().getResponse().getStatus();
                    if (found != expected) {
                        wrong.add(entry.getKey() + " in " + status + " by " + role + ": " + found + ", not " + expected);
                    }
                }
            }
        }
        assertThat(wrong).isEmpty();
    }

    /** The buttons on the page and the check of the server are the same table. */
    @Test
    void thePageGetsOnlyTheButtonsThatWork() throws Exception {
        for (TicketStatus status : TicketStatus.values()) {
            for (boolean withQuestion : new boolean[] {false, true}) {
                String ticketNo = ticketIn(status, withQuestion);
                for (Role role : browsers.keySet()) {
                    List<String> expected = plan.entrySet().stream()
                            .filter(line -> (line.getValue().who() == role || role == Role.OVERALL_ADMIN) && line.getValue().from().contains(status))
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
