package com.datasoft.uir.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.report.ReportText;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * The most important rule of UIR: the name of a developer reaches only the PM of the ticket, that developer and the Overall
 * Administrator. Calls every GET address of the API as every kind of person. A new address is tested by itself, because the list
 * comes from api-paths.txt, which must have every address.
 */
class DeveloperNameLeakTest extends TicketFlow {

    private static final String NAME = "Zubayda Qursholi";

    /** Lists of people, not of tickets. The Datasoft Administrator adds the developers and builds the teams (UC5). */
    private static boolean isPeopleList(String who, String path) {
        return who.equals("Datasoft Administrator") && (path.startsWith("/users") || path.startsWith("/teams"));
    }

    @Test
    void theNameReachesOnlyThoseWhoMayKnowIt() throws Exception {
        newCompany();
        linkDatasoft();
        jdbc.sql("UPDATE app_user SET full_name = ? WHERE id = ?").params(NAME, developer.getId()).update();
        AppUser colleague = person(Role.DEVELOPER, null);
        AppUser askedPm = person(Role.PROJECT_MANAGER, null);
        jdbc.sql("INSERT INTO team_member (team_id, developer_id) VALUES (?, ?)").params(team, colleague.getId()).update();

        Browser root = logIn(reporter);
        Browser boss = logIn(supervisor);
        Browser sadia = logIn(analyzer);
        Browser arif = logIn(pm);
        Browser zubayda = logIn(developer);
        Browser other = logIn(colleague);
        List<String> tickets = new ArrayList<>();
        for (String state : List.of("PLANNED", "WORKING", "PENDING", "CHECK", "SOLVED")) {
            String ticketNo = submit(root, "Problem " + state);
            act(boss, ticketNo, "start-review", "");
            act(boss, ticketNo, "send-to-datasoft", "\"productId\":" + product.getId()).andExpect(status().isOk());
            act(sadia, ticketNo, "route-to-pm", "\"teamId\":" + team + ",\"pmId\":" + pm.getId()).andExpect(status().isOk());
            act(arif, ticketNo, "plan", "\"priority\":\"HIGH\",\"developerIds\":[%d,%d]".formatted(developer.getId(), colleague.getId())).andExpect(status().isOk());
            act(zubayda, ticketNo, "ask-pm-for-help", "\"text\":\"Help\"").andExpect(status().isOk());
            zubayda.post("/tickets/" + ticketNo + "/notes", "{\"expectedVersion\":" + version(ticketNo) + ",\"visibility\":\"DATASOFT\",\"text\":\"Seen\"}").andExpect(status().isOk());
            String done = "\"workStatus\":\"DONE\",\"note\":\"n\"";
            switch (state) {
                case "WORKING" -> act(zubayda, ticketNo, "set-work-status", "\"workStatus\":\"WORKING\"").andExpect(status().isOk());
                case "PENDING" -> act(zubayda, ticketNo, "set-work-status", "\"workStatus\":\"PENDING\",\"pendingReason\":\"OTHER\",\"note\":\"n\"").andExpect(status().isOk());
                case "CHECK", "SOLVED" -> {
                    act(zubayda, ticketNo, "set-work-status", done).andExpect(status().isOk());
                    act(other, ticketNo, "set-work-status", done).andExpect(status().isOk());
                }
                default -> {
                }
            }
            if (state.equals("CHECK")) {
                act(arif, ticketNo, "reject-fix", "\"note\":\"Again\",\"developerIds\":[" + developer.getId() + "]").andExpect(status().isOk());
                act(zubayda, ticketNo, "set-work-status", done).andExpect(status().isOk());
            }
            if (state.equals("SOLVED")) {
                act(arif, ticketNo, "approve-fix", "\"publicNote\":\"Works again\"").andExpect(status().isOk());
            }
            // A PM of another team who is asked for an opinion sees the ticket too.
            jdbc.sql("INSERT INTO ticket_return (ticket_id, reason, returned_by, returned_at) SELECT id, 'R', ?, submitted_at FROM ticket WHERE ticket_no = ?")
                    .params(analyzer.getId(), ticketNo).update();
            jdbc.sql("""
                    INSERT INTO ticket_dispute (ticket_id, return_id, stage, client_reason, opened_by, opened_at, recheck_pm_id, pm_asked_at)
                    SELECT t.id, r.id, 'RECHECK', 'C', ?, t.submitted_at, ?, t.submitted_at FROM ticket t JOIN ticket_return r ON r.ticket_id = t.id WHERE t.ticket_no = ?""")
                    .params(supervisor.getId(), askedPm.getId(), ticketNo).update();
            tickets.add(ticketNo);
        }
        long file = upload(zubayda, "test.txt");
        long draft = root.read(root.post("/ticket-drafts", "{\"title\":\"Draft\"}")).path("id").asLong();

        Map<String, Browser> others = new LinkedHashMap<>();
        others.put("Root User", root);
        others.put("Client Supervisor", boss);
        others.put("Internal Solver", logIn(solver));
        others.put("Client Administrator", logIn(clientAdmin));
        others.put("Issue Analyzer", sadia);
        others.put("Datasoft Administrator", logIn(datasoftAdmin));
        others.put("PM who was asked", logIn(askedPm));
        others.put("another developer of the ticket", other);

        List<String> paths = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("src/test/resources/api-paths.txt"))) {
            if (line.startsWith("GET ")) {
                for (String ticketNo : line.contains("{ticketNo}") ? tickets : List.of("")) {
                    String path = line.substring(4).strip().replace("{ticketNo}", ticketNo).replace("{channel}", "PM_DEVELOPER").replace("{token}", "x");
                    long id = path.startsWith("/files") ? file : path.startsWith("/users") ? developer.getId() : path.startsWith("/teams") ? team
                            : path.startsWith("/ticket-drafts") ? draft : client.getId();
                    paths.add(path.replace("{id}", String.valueOf(id)));
                }
            }
        }
        paths.add("/tickets?q=" + NAME.split(" ")[0]);
        paths.add("/tickets?size=100");
        for (String ticketNo : tickets) {
            paths.add("/tickets/" + ticketNo + "/history?size=100");
            paths.add("/tickets/" + ticketNo + "/deadline-suggestion?priority=HIGH");
        }
        String period = "?from=2026-12-01&to=2026-12-31";
        paths.addAll(List.of("/reports/summary" + period, "/reports/developers" + period, "/tickets?sort=STATUS", "/tickets?group=OPEN", "/admin/audit-log?kind=TICKET"));
        paths.add("/tickets/similar?productId=" + product.getId() + "&text=Problem");
        assertThat(paths).hasSizeGreaterThan(60);

        List<String> leaks = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger good = new AtomicInteger();
        together(others.entrySet().stream().<Work>map(one -> () -> {
            for (String path : paths) {
                MockHttpServletResponse answer = one.getValue().get(path).andReturn().getResponse();
                if (answer.getStatus() == 200) {
                    good.incrementAndGet();
                }
                String text = answer.getContentAsString(StandardCharsets.UTF_8);
                if ((text.contains("Zubayda") || text.contains("Qursholi") || text.contains(developer.getEmail())) && !isPeopleList(one.getKey(), path)) {
                    leaks.add(one.getKey() + ": " + path);
                }
            }
        }).toList());
        assertThat(leaks).isEmpty();

        // The files are packed, so they are opened first.
        for (Map.Entry<String, Browser> one : others.entrySet()) {
            for (String format : List.of("xlsx", "pdf")) {
                MockHttpServletResponse report = one.getValue().get("/reports/summary/export" + period + "&format=" + format).andReturn().getResponse();
                assertThat(report.getStatus() == 200 ? ReportText.read(format, report.getContentAsByteArray()) : "").as(one.getKey() + " " + format).doesNotContain("Zubayda", "Qursholi");
            }
        }
        for (String format : List.of("xlsx", "pdf")) {
            assertThat(ReportText.read(format, arif.get("/reports/summary/export" + period + "&format=" + format).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray())).contains(NAME);
        }
        assertThat(good.get()).as("answers that were really read").isGreaterThan(150);

        // Also not in what is sent to them.
        assertThat(jdbc.sql("""
                SELECT CONCAT(u.role, ': ', n.title) FROM notification n JOIN app_user u ON u.id = n.user_id
                WHERE (n.title LIKE '%Zubayda%' OR n.body LIKE '%Zubayda%') AND n.user_id NOT IN (:allowed)""")
                .param("allowed", List.of(pm.getId(), developer.getId())).query(String.class).list()).isEmpty();

        // Also not in an email. The recipient decides, because a person can be the backup of someone.
        String withName = "SELECT DISTINCT recipient FROM outbound_message WHERE template = 'NOTIFICATION' AND CAST(payload AS CHAR) LIKE '%Zubayda%'";
        assertThat(jdbc.sql(withName).query(String.class).list()).contains(pm.getEmail()).isSubsetOf(pm.getEmail(), developer.getEmail());

        // The test itself works only when the right people do get the name.
        String first = "/tickets/" + tickets.getFirst();
        for (Browser may : List.of(arif, logIn(person(Role.OVERALL_ADMIN, null)))) {
            assertThat(may.get(first).andReturn().getResponse().getContentAsString()).contains(NAME);
        }
        assertThat(zubayda.get(first).andReturn().getResponse().getContentAsString()).contains("Seen");
        assertThat(zubayda.get("/auth/me").andReturn().getResponse().getContentAsString()).contains(NAME);
    }
}
