package com.datasoft.uir.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.ticket.TicketFlow;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** UC26, the history of the whole system. */
class SystemHistoryTest extends TicketFlow {

    private Browser shamima;

    @BeforeEach
    void company() throws Exception {
        // Other tests write to the same history. On this later day the lines of this test are the newest.
        clock.set(Instant.parse("2031-03-04T04:00:00Z"));
        newCompany();
        linkDatasoft();
        shamima = logIn(person(Role.OVERALL_ADMIN, null));
    }

    private List<String> texts(String query) throws Exception {
        List<String> found = new ArrayList<>();
        shamima.read(shamima.get("/admin/audit-log?size=100" + query).andExpect(status().isOk())).path("items").forEach(line -> found.add(line.path("message").asString()));
        return found;
    }

    @Test
    void ticketsAndChangesAreInOneListTheNewestFirst() throws Exception {
        Browser root = logIn(reporter);
        clock.forward(java.time.Duration.ofSeconds(1));
        String ticketNo = submit(root, "Printer");
        clock.forward(java.time.Duration.ofSeconds(1));
        logIn(datasoftAdmin).post("/users/" + developer.getId() + "/deactivate", "{}").andExpect(status().isNoContent());
        clock.forward(java.time.Duration.ofSeconds(1));
        act(shamima, ticketNo, "admin-set-status", "\"holder\":\"CLIENT_SUPERVISOR\",\"adminReason\":\"Asked by phone\"").andExpect(status().isOk());
        JsonNode lines = shamima.read(shamima.get("/admin/audit-log?size=3").andExpect(status().isOk())).path("items");
        assertThat(lines.path(0).path("message").asString()).isEqualTo("Moved the ticket to the Client Supervisor. Reason of the administrator: Asked by phone");
        assertThat(lines.path(0).path("ticketNo").asString()).isEqualTo(ticketNo);
        assertThat(lines.path(0).path("kind").asString()).isEqualTo("TICKET");
        assertThat(lines.path(1).path("message").asString()).isEqualTo("Turned off the account of " + developer.getFullName());
        assertThat(lines.path(1).path("kind").asString()).isEqualTo("USER");
        assertThat(lines.path(1).path("actorName").asString()).isEqualTo(datasoftAdmin.getFullName());
        assertThat(lines.path(2).path("message").asString()).isEqualTo("Reported the problem");
        assertThat(texts("&kind=USER")).contains("Turned off the account of " + developer.getFullName()).doesNotContain("Reported the problem");
        assertThat(texts("&kind=TICKET")).contains("Reported the problem").noneMatch(text -> text.startsWith("Turned off"));
        assertThat(texts("&from=2031-03-05")).isEmpty();
        assertThat(texts("&to=2031-03-03")).noneMatch(text -> text.contains("Asked by phone"));
    }

    @Test
    void everyPageHasOtherLines() throws Exception {
        Browser root = logIn(reporter);
        for (int i = 0; i < 6; i++) {
            submit(root, "Printer " + i);
        }
        List<String> numbers = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            shamima.read(shamima.get("/admin/audit-log?kind=TICKET&size=2&page=" + page).andExpect(jsonPath("$.items", hasSize(2)))).path("items").forEach(line -> numbers.add(line.path("ticketNo").asString()));
        }
        assertThat(numbers).doesNotHaveDuplicates();
        shamima.get("/admin/audit-log?size=100&page=101").andExpect(status().is(422));
    }

    /** It has names of developers and the inside steps of all clients. A tick in the table of rights must not open it (4.2). */
    @Test
    void onlyTheOverallAdministratorReadsIt() throws Exception {
        for (AppUser user : List.of(reporter, supervisor, clientAdmin, analyzer, pm, developer, datasoftAdmin)) {
            logIn(user).get("/admin/audit-log").andExpect(status().isForbidden());
        }
        jdbc.sql("INSERT INTO role_permission (role, permission_code) VALUES ('DATASOFT_ADMIN', 'AUDIT_VIEW')").update();
        try {
            logIn(datasoftAdmin).get("/admin/audit-log").andExpect(status().isForbidden());
        } finally {
            jdbc.sql("DELETE FROM role_permission WHERE role = 'DATASOFT_ADMIN' AND permission_code = 'AUDIT_VIEW'").update();
        }
    }

    @Test
    void aChangeIsAReadableSentence() {
        Map<String, Object> phone = Map.of("phone", Map.of("old", "017", "new", "018"));
        assertThat(HistoryTexts.ofChange("USER_CHANGED", "Rumana Haque", phone)).isEqualTo("Changed the account of Rumana Haque: phone from 017 to 018");
        assertThat(HistoryTexts.ofChange("RIGHT_GIVEN", null, Map.of("role", "Client Administrator", "right", "See reports"))).isEqualTo("Gave the right “See reports” to Client Administrator");
        assertThat(HistoryTexts.ofChange("SOMETHING_NEW", null, Map.of())).isEqualTo("Something new");
    }
}
