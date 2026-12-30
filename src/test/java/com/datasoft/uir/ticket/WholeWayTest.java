package com.datasoft.uir.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.user.Role;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.ResultActions;

/** One ticket from the report to the closing, through the API, with every role (phase 12). */
@ExtendWith(OutputCaptureExtension.class)
class WholeWayTest extends TicketFlow {

    private ResultActions dispute(Browser browser, String ticketNo, String step, String fields) throws Exception {
        return browser.post("/tickets/" + ticketNo + "/dispute/" + step, "{\"expectedVersion\":" + version(ticketNo) + (fields.isEmpty() ? "" : "," + fields) + "}");
    }

    @Test
    void oneTicketGoesTheWholeWay(CapturedOutput output) throws Exception {
        newCompany();
        linkDatasoft();
        Browser root = logIn(reporter);
        Browser boss = logIn(supervisor);
        Browser fixer = logIn(solver);
        Browser clientBoss = logIn(clientAdmin);
        Browser sadia = logIn(analyzer);
        Browser arif = logIn(pm);
        Browser rakib = logIn(developer);
        Browser datasoftBoss = logIn(datasoftAdmin);
        Browser overall = logIn(person(Role.OVERALL_ADMIN, null));

        // The client tries it first.
        String no = submit(root, "SMS arrives twice");
        act(boss, no, "start-review", "").andExpect(status().isOk());
        act(boss, no, "ask-reporter", "\"question\":\"Since when?\"").andExpect(status().isOk());
        act(root, no, "answer-reporter", "\"answer\":\"Since Monday\"").andExpect(status().isOk());
        act(boss, no, "assign-solver", "\"solverId\":%d,\"priority\":\"HIGH\"".formatted(solver.getId())).andExpect(status().isOk());
        act(fixer, no, "start-inside", "").andExpect(status().isOk());
        act(fixer, no, "send-back", "\"note\":\"Not in our office\"").andExpect(status().isOk());

        // Datasoft says no, the client disagrees, and both administrators decide.
        act(boss, no, "send-to-datasoft", "\"productId\":" + product.getId()).andExpect(status().isOk());
        act(sadia, no, "return", "\"reason\":\"The operator is slow\",\"fileIds\":[" + upload(sadia, "send-log.txt") + "]").andExpect(jsonPath("$.status").value("RETURNED"));
        act(boss, no, "disagree", "\"reason\":\"See the letter\",\"stopsOurBusiness\":false,\"fileIds\":[" + upload(boss, "letter.txt") + "]").andExpect(status().isOk());
        dispute(sadia, no, "ask-pm", "\"pmId\":" + pm.getId()).andExpect(status().isOk());
        dispute(arif, no, "pm-opinion", "\"owner\":\"CLIENT\",\"text\":\"The log shows it\"").andExpect(status().isOk());
        dispute(sadia, no, "recheck", "\"owner\":\"CLIENT\",\"note\":\"Still the operator\"").andExpect(status().isOk());
        dispute(datasoftBoss, no, "proposal", "\"owner\":\"DATASOFT\",\"note\":\"Our service sent it twice\"").andExpect(status().isOk());
        dispute(clientBoss, no, "proposal/confirm", "").andExpect(jsonPath("$.dispute.finalOwner").value("DATASOFT"));

        boss.post("/tickets/" + no + "/chats/CLIENT_DATASOFT/messages", "{\"clientMessageId\":\"" + UUID.randomUUID() + "\",\"text\":\"Private words of the chat\"}").andExpect(status().is2xxSuccessful());

        // The work. The decision already gave it to the PM who was asked.
        fix(arif, rakib, no);

        // It comes back once, and a wrong step is corrected.
        act(root, no, "feedback-not-working", "\"reason\":\"Two SMS again\"").andExpect(jsonPath("$.status").value("WITH_DATASOFT"));
        act(overall, no, "admin-set-status", "\"holder\":\"PROJECT_MANAGER\",\"adminReason\":\"Asked by phone\"").andExpect(status().is2xxSuccessful());
        fix(arif, rakib, no);
        act(root, no, "feedback-works", "").andExpect(status().isOk());
        act(boss, no, "confirm-close", "").andExpect(jsonPath("$.status").value("CLOSED"));
        act(root, no, "rate", "\"stars\":5").andExpect(status().isOk());

        // The log never has the text of a chat or a file (9.3).
        assertThat(output.getAll()).doesNotContain("Private words of the chat", "Content of send-log.txt", "Content of letter.txt");

        // Everyone can still read it. Only the PM and the Overall Administrator read the name of the developer.
        String name = developer.getFullName();
        for (Browser reader : List.of(root, boss, clientBoss, sadia, datasoftBoss)) {
            for (String path : List.of("/tickets/" + no, "/tickets/" + no + "/tracking", "/dashboard")) {
                assertThat(reader.get(path).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).as(path).doesNotContain(name);
            }
        }
        for (Browser reader : List.of(arif, overall)) {
            assertThat(reader.get("/tickets/" + no + "/history?size=100").andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).contains(name);
        }
        rakib.get("/tickets/" + no).andExpect(jsonPath("$.status").value("CLOSED"));
        // The solver gave it back, so it is not on the own list any more.
        fixer.get("/tickets/" + no).andExpect(status().isNotFound());
        assertThat(jdbc.sql("SELECT COUNT(DISTINCT e.actor_role) FROM ticket_event e JOIN ticket t ON t.id = e.ticket_id WHERE t.ticket_no = ? AND e.actor_role <> 'SYSTEM'").param(no).query(Long.class).single())
                .as("every role did something").isEqualTo(9);
    }

    private void fix(Browser arif, Browser rakib, String no) throws Exception {
        act(arif, no, "plan", "\"priority\":\"HIGH\",\"developerIds\":[" + developer.getId() + "]").andExpect(jsonPath("$.status").value("PLANNED"));
        act(rakib, no, "set-work-status", "\"workStatus\":\"WORKING\"").andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        act(rakib, no, "set-work-status", "\"workStatus\":\"DONE\",\"note\":\"One queue\"").andExpect(status().isOk());
        act(arif, no, "approve-fix", "\"publicNote\":\"One SMS for one payment\"").andExpect(jsonPath("$.status").value("SOLVED"));
    }
}
