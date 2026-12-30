package com.datasoft.uir.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.client.Client;
import com.datasoft.uir.client.ClientProduct;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** UC10, UC12 and UC13, and the lines of "Done when" of phase 5. */
class DisputeTest extends TicketFlow {

    private Browser root;
    private Browser boss;
    private Browser sadia;
    private Browser arif;
    private Browser clientBoss;
    private Browser datasoftBoss;

    @BeforeEach
    void company() throws Exception {
        newCompany();
        linkDatasoft();
        root = logIn(reporter);
        boss = logIn(supervisor);
        sadia = logIn(analyzer);
        arif = logIn(pm);
        clientBoss = logIn(clientAdmin);
        datasoftBoss = logIn(datasoftAdmin);
    }

    private String inReview() throws Exception {
        String ticketNo = submit(root, "SMS is late");
        act(boss, ticketNo, "start-review", "");
        return ticketNo;
    }

    private ResultActions send(String ticketNo) throws Exception {
        return act(boss, ticketNo, "send-to-datasoft", "\"productId\":%d,\"summary\":\"Short\"".formatted(product.getId()));
    }

    private String sent() throws Exception {
        String ticketNo = inReview();
        send(ticketNo).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITH_DATASOFT")).andExpect(jsonPath("$.withNow").value("Datasoft team"));
        return ticketNo;
    }

    private String returned() throws Exception {
        String ticketNo = sent();
        act(sadia, ticketNo, "return", "\"reason\":\"The operator is slow\",\"fileIds\":[" + upload(sadia, "send-log.txt") + "]").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"));
        return ticketNo;
    }

    private String disagreed(boolean stops) throws Exception {
        String ticketNo = returned();
        act(boss, ticketNo, "disagree", "\"reason\":\"See the letter\",\"stopsOurBusiness\":%s,\"fileIds\":[%d]".formatted(stops, upload(boss, "letter.txt")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITH_DATASOFT"));
        return ticketNo;
    }

    private ResultActions dispute(Browser browser, String ticketNo, String step, String fields) throws Exception {
        return browser.post("/tickets/" + ticketNo + "/dispute/" + step, "{\"expectedVersion\":" + version(ticketNo) + (fields.isEmpty() ? "" : "," + fields) + "}");
    }

    /** The PM and the Analyzer say no, so both administrators must decide. */
    private String undecided(boolean stops) throws Exception {
        String ticketNo = disagreed(stops);
        dispute(sadia, ticketNo, "ask-pm", "\"pmId\":" + pm.getId()).andExpect(status().isOk());
        dispute(arif, ticketNo, "pm-opinion", "\"owner\":\"CLIENT\",\"text\":\"The log shows it\"").andExpect(status().isOk());
        dispute(sadia, ticketNo, "recheck", "\"owner\":\"CLIENT\",\"note\":\"Still the operator\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.dispute.stage").value("ADMIN_DECISION"));
        return ticketNo;
    }

    // ---- sending

    @Test
    void onlySupportedProductsOfAReadyClientAreSent() throws Exception {
        String ticketNo = inReview();
        ClientProduct office = save(data -> {
            ClientProduct row = new ClientProduct();
            row.setClient(em.getReference(Client.class, client.getId()));
            row.setName("Office equipment");
            em.persist(row);
            return row;
        });
        act(boss, ticketNo, "send-to-datasoft", "\"productId\":" + office.getId()).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("PRODUCT_NOT_SUPPORTED"));
        boss.get("/tickets/" + ticketNo + "/datasoft-preview?productId=" + office.getId()).andExpect(jsonPath("$.canSend").value(false))
                .andExpect(jsonPath("$.problem").value("PRODUCT_NOT_SUPPORTED"));

        jdbc.sql("UPDATE project_team SET pm_id = NULL WHERE id = ?").param(team).update();
        send(ticketNo).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("CLIENT_NOT_READY")).andExpect(jsonPath("$.detail").value(containsString("PM")));
        jdbc.sql("UPDATE project_team SET pm_id = ? WHERE id = ?").params(pm.getId(), team).update();
        jdbc.sql("UPDATE client_analyzer SET is_primary = FALSE WHERE client_id = ?").param(client.getId()).update();
        send(ticketNo).andExpect(status().is(422)).andExpect(jsonPath("$.detail").value(containsString("an Analyzer")));
        jdbc.sql("UPDATE client_analyzer SET is_primary = TRUE WHERE client_id = ?").param(client.getId()).update();

        sadia.get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        boss.get("/tickets/" + ticketNo + "/datasoft-preview").andExpect(jsonPath("$.canSend").value(true)).andExpect(jsonPath("$.title").value("SMS is late"));
        send(ticketNo).andExpect(status().isOk());
        sadia.get("/tickets/" + ticketNo).andExpect(status().isOk()).andExpect(jsonPath("$.view").value("DATASOFT")).andExpect(jsonPath("$.datasoftSummary").value("Short"));
        boss.get("/tickets/" + ticketNo + "/datasoft-preview").andExpect(status().isConflict());
    }

    @Test
    void duringLeaveTheBackupAnalyzerGetsIt() throws Exception {
        AppUser lamia = person(Role.ISSUE_ANALYZER, null);
        jdbc.sql("UPDATE app_user SET backup_user_id = ? WHERE id = ?").params(lamia.getId(), analyzer.getId()).update();
        jdbc.sql("INSERT INTO user_leave (user_id, start_date, end_date) VALUES (?, '2026-12-30', '2026-12-30')").param(analyzer.getId()).update();
        String ticketNo = sent();
        assertThat(column(ticketNo, "analyzer_id")).isEqualTo(lamia.getId().toString());
        logIn(lamia).get("/tickets/" + ticketNo).andExpect(status().isOk());
    }

    /** Every private text and name of the client has the word "hidden". No answer for Datasoft may have it. */
    @Test
    void nothingFromInsideTheClientReachesDatasoft() throws Exception {
        jdbc.sql("UPDATE app_user SET full_name = 'Imran Hidden' WHERE id = ?").param(solver.getId()).update();
        jdbc.sql("UPDATE app_user SET full_name = 'Sharmin Hidden' WHERE id = ?").param(clientAdmin.getId()).update();
        String ticketNo = inReview();
        act(boss, ticketNo, "ask-reporter", "\"question\":\"hidden question\"").andExpect(status().isOk());
        long secret = upload(root, "hidden.txt");
        act(root, ticketNo, "answer-reporter", "\"answer\":\"hidden answer\",\"fileIds\":[" + secret + "]").andExpect(status().isOk());
        act(boss, ticketNo, "assign-solver", "\"solverId\":%d,\"priority\":\"HIGH\",\"note\":\"hidden note\"".formatted(solver.getId())).andExpect(status().isOk());
        Browser imran = logIn(solver);
        act(imran, ticketNo, "start-inside", "").andExpect(status().isOk());
        act(imran, ticketNo, "hold-inside", "\"reason\":\"hidden reason\"").andExpect(status().isOk());
        act(imran, ticketNo, "send-back", "\"note\":\"hidden try\"").andExpect(status().isOk());
        send(ticketNo).andExpect(status().isOk());

        act(sadia, ticketNo, "route-to-pm", "\"teamId\":%d,\"pmId\":%d".formatted(team, pm.getId())).andExpect(status().isOk());
        act(arif, ticketNo, "plan", "\"priority\":\"HIGH\",\"developerIds\":[" + developer.getId() + "]").andExpect(status().isOk());
        Browser rakib = logIn(developer);
        for (Browser reader : List.of(sadia, arif, rakib, datasoftBoss)) {
            for (String path : List.of("", "/tracking", "/choices")) {
                reader.get("/tickets/" + ticketNo + path).andExpect(status().isOk()).andExpect(content().string(not(containsString("idden"))));
            }
            reader.get("/tickets?q=" + ticketNo).andExpect(jsonPath("$.total").value(1)).andExpect(content().string(not(containsString("idden"))));
            reader.get("/files/" + secret).andExpect(status().isNotFound());
        }
        for (Browser reader : List.of(sadia, arif, datasoftBoss)) {
            reader.get("/tickets/" + ticketNo + "/history").andExpect(status().isOk()).andExpect(content().string(not(containsString("idden"))));
        }
        assertThat(jdbc.sql("SELECT CONCAT(title, COALESCE(body, '')) FROM notification WHERE user_id IN (?, ?, ?, ?)")
                .params(analyzer.getId(), pm.getId(), developer.getId(), datasoftAdmin.getId()).query(String.class).list()).isNotEmpty().noneMatch(text -> text.contains("idden"));
    }

    /** The other direction: the client never sees a developer or a private note of Datasoft. */
    @Test
    void namesAndNotesOfDatasoftStayThere() throws Exception {
        jdbc.sql("UPDATE app_user SET full_name = 'Rakib Hidden' WHERE id = ?").param(developer.getId()).update();
        jdbc.sql("UPDATE app_user SET full_name = 'Arif Hidden' WHERE id = ?").param(pm.getId()).update();
        String ticketNo = sent();
        act(sadia, ticketNo, "route-to-pm", "\"teamId\":%d,\"pmId\":%d,\"note\":\"hidden note\"".formatted(team, pm.getId())).andExpect(status().isOk());
        act(arif, ticketNo, "plan", "\"priority\":\"HIGH\",\"note\":\"hidden plan\",\"developerIds\":[" + developer.getId() + "]").andExpect(status().isOk());
        for (Browser reader : List.of(root, boss, clientBoss)) {
            for (String path : List.of("", "/tracking", "/choices")) {
                reader.get("/tickets/" + ticketNo + path).andExpect(status().isOk()).andExpect(content().string(not(containsString("idden"))));
            }
        }
        // The Analyzer and the Datasoft Administrator see the PM, but not the developer.
        for (Browser reader : List.of(sadia, datasoftBoss)) {
            for (String path : List.of("", "/tracking", "/history")) {
                reader.get("/tickets/" + ticketNo + path).andExpect(content().string(not(containsString("Rakib"))));
            }
        }
        arif.get("/tickets/" + ticketNo).andExpect(jsonPath("$.view").value("PM")).andExpect(jsonPath("$.assignees[0].fullName").value("Rakib Hidden"));
        logIn(developer).get("/tickets/" + ticketNo).andExpect(jsonPath("$.view").value("DEVELOPER")).andExpect(jsonPath("$.myWorkStatus").value("TODO"));
    }

    // ---- questions and routing

    @Test
    void afterTheAnswerTheTicketGoesBackToWhereItWas() throws Exception {
        String ticketNo = sent();
        act(sadia, ticketNo, "route-to-pm", "\"teamId\":%d,\"pmId\":%d".formatted(team, pm.getId()));
        act(arif, ticketNo, "plan", "\"priority\":\"HIGH\",\"developerIds\":[" + developer.getId() + "]").andExpect(jsonPath("$.dueAt").value("2026-12-31T04:00:00Z"));
        clock.forward(Duration.ofHours(1));
        act(sadia, ticketNo, "ask-client", "\"question\":\"Five numbers please\"").andExpect(jsonPath("$.status").value("WAITING_FOR_CLIENT")).andExpect(jsonPath("$.clockStopped").value(true));
        // The question is for the leaders of the client only.
        boss.get("/tickets/" + ticketNo).andExpect(content().string(containsString("Five numbers")));
        root.get("/tickets/" + ticketNo).andExpect(content().string(not(containsString("Five numbers"))));
        root.get("/tickets/" + ticketNo + "/tracking").andExpect(content().string(not(containsString("Five numbers"))));

        clock.forward(Duration.ofHours(2));
        long file = upload(boss, "numbers.txt");
        act(boss, ticketNo, "answer-client", "\"answer\":\"Here\",\"fileIds\":[" + file + "]").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PLANNED"))
                // Two hours later than before, because the clock stopped for two working hours.
                .andExpect(jsonPath("$.dueAt").value("2026-12-31T06:00:00Z")).andExpect(jsonPath("$.clockStopped").value(false));
        assertThat(column(ticketNo, "pm_id")).isEqualTo(pm.getId().toString());
        sadia.get("/files/" + file).andExpect(status().isOk());
        root.get("/files/" + file).andExpect(status().isNotFound());
    }

    @Test
    void generalRequestsGoToTheDatasoftAdministratorWithADeadline() throws Exception {
        String ticketNo = root.read(root.post("/tickets", newTicketBody("New login", "").replace("HIGH", "LOW"))).path("ticketNo").asString();
        act(boss, ticketNo, "start-review", "");
        send(ticketNo);
        act(sadia, ticketNo, "route-to-general", "\"datasoftAdminId\":" + pm.getId()).andExpect(status().is(422));
        act(sadia, ticketNo, "route-to-general", "\"datasoftAdminId\":" + datasoftAdmin.getId()).andExpect(jsonPath("$.status").value("PLANNED"))
                .andExpect(jsonPath("$.priority").value("NORMAL")).andExpect(jsonPath("$.dueAt").isNotEmpty()).andExpect(jsonPath("$.route").value("DATASOFT_GENERAL"));
    }

    @Test
    void thePmMustLeadATeamOfTheClient() throws Exception {
        String ticketNo = sent();
        AppUser other = person(Role.PROJECT_MANAGER, null);
        sadia.get("/tickets/" + ticketNo + "/choices").andExpect(jsonPath("$.pms.length()").value(1)).andExpect(jsonPath("$.pms[0].suggested").value(true));
        act(sadia, ticketNo, "route-to-pm", "\"teamId\":%d,\"pmId\":%d".formatted(team, other.getId())).andExpect(status().is(422));
        act(sadia, ticketNo, "route-to-pm", "\"teamId\":%d,\"pmId\":%d".formatted(team, pm.getId())).andExpect(status().isOk());
        // Now it is with the PM.
        act(sadia, ticketNo, "return", "\"reason\":\"x\",\"fileIds\":[" + upload(sadia, "a.txt") + "]").andExpect(status().isConflict());
    }

    // ---- return and dispute

    @Test
    void aReturnNeedsProofAndTheClientCanAccept() throws Exception {
        String ticketNo = sent();
        act(sadia, ticketNo, "return", "\"reason\":\"No\",\"fileIds\":[]").andExpect(status().isBadRequest());
        act(sadia, ticketNo, "return", "\"reason\":\"No\"").andExpect(status().isBadRequest());
        act(sadia, ticketNo, "return", "\"reason\":\"No\",\"fileIds\":[999999999]").andExpect(status().is(422));
        assertThat(column(ticketNo, "status")).isEqualTo("WITH_DATASOFT");

        long proof = upload(sadia, "send-log.txt");
        act(sadia, ticketNo, "return", "\"reason\":\"The operator is slow\",\"fileIds\":[" + proof + "]").andExpect(status().isOk());
        boss.get("/tickets/" + ticketNo).andExpect(jsonPath("$.returned.reason").value("The operator is slow")).andExpect(jsonPath("$.returned.files[0].id").value(proof));
        // 11.2: not for the Root User.
        root.get("/tickets/" + ticketNo).andExpect(jsonPath("$.returned.files").isEmpty());
        root.get("/files/" + proof).andExpect(status().isNotFound());
        boss.get("/files/" + proof).andExpect(status().isOk());

        act(boss, ticketNo, "accept-return", "").andExpect(jsonPath("$.status").value("IN_REVIEW"));
        act(boss, ticketNo, "assign-solver", "\"solverId\":%d,\"priority\":\"HIGH\"".formatted(solver.getId())).andExpect(status().isOk());
        Browser imran = logIn(solver);
        act(imran, ticketNo, "hold-inside", "\"reason\":\"No part\"").andExpect(jsonPath("$.status").value("ON_HOLD"));
        imran.get("/tickets/" + ticketNo).andExpect(jsonPath("$.returned.files").isEmpty());
        // ON_HOLD is also a status of Datasoft, but this ticket is not theirs any more.
        act(sadia, ticketNo, "ask-client", "\"question\":\"x\"").andExpect(status().isConflict());
        sadia.get("/tickets/" + ticketNo).andExpect(jsonPath("$.availableActions").value(contains("ADD_NOTE"))).andExpect(content().string(not(containsString("No part"))));
        act(imran, ticketNo, "solve-inside", "\"solutionNote\":\"Inside secret\"").andExpect(status().isOk());
        sadia.get("/tickets/" + ticketNo).andExpect(content().string(not(containsString("Inside secret"))));
    }

    @Test
    void thePmOpensTheTicketOnlyAfterTheQuestion() throws Exception {
        String ticketNo = disagreed(false);
        AppUser shihab = person(Role.PROJECT_MANAGER, null);
        Browser asked = logIn(shihab);
        arif.get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        asked.get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        dispute(sadia, ticketNo, "recheck", "\"owner\":\"DATASOFT\",\"note\":\"x\"").andExpect(status().isConflict());
        // While the dispute is open, the Analyzer cannot get around it.
        act(sadia, ticketNo, "return", "\"reason\":\"x\",\"fileIds\":[" + upload(sadia, "a.txt") + "]").andExpect(status().isConflict());
        act(sadia, ticketNo, "route-to-pm", "\"teamId\":%d,\"pmId\":%d".formatted(team, pm.getId())).andExpect(status().isConflict());

        dispute(sadia, ticketNo, "ask-pm", "\"pmId\":" + shihab.getId()).andExpect(status().isOk());
        arif.get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        asked.get("/tickets/" + ticketNo).andExpect(status().isOk()).andExpect(jsonPath("$.availableActions").value(hasItem("DISPUTE_PM_OPINION")));
        dispute(asked, ticketNo, "pm-opinion", "\"owner\":\"DATASOFT\",\"text\":\"hidden opinion\"").andExpect(status().isOk());
        for (Browser reader : List.of(root, boss, clientBoss)) {
            reader.get("/tickets/" + ticketNo).andExpect(content().string(not(containsString("hidden opinion"))));
            reader.get("/tickets/" + ticketNo + "/tracking").andExpect(content().string(not(containsString("opinion"))));
        }
        dispute(sadia, ticketNo, "recheck", "\"owner\":\"DATASOFT\",\"note\":\"hidden recheck\"").andExpect(jsonPath("$.dispute.finalOwner").value("DATASOFT"))
                .andExpect(jsonPath("$.pmName").value(shihab.getFullName()));
        boss.get("/tickets/" + ticketNo).andExpect(content().string(not(containsString("hidden")))).andExpect(jsonPath("$.dispute.finalOwner").value("DATASOFT"));
        // Decided: it is from Datasoft. It can never be returned again.
        jdbc.sql("UPDATE ticket SET pm_id = NULL WHERE ticket_no = ?").param(ticketNo).update();
        act(sadia, ticketNo, "return", "\"reason\":\"x\",\"fileIds\":[" + upload(sadia, "b.txt") + "]").andExpect(status().isConflict());
    }

    @Test
    void withAStoppedBusinessTheWorkGoesOn() throws Exception {
        String ticketNo = disagreed(true);
        assertThat(jdbc.sql("SELECT level FROM notification WHERE user_id = ?").param(pm.getId()).query(String.class).list()).containsExactly("CRITICAL");
        act(arif, ticketNo, "plan", "\"priority\":\"CRITICAL\",\"developerIds\":[" + developer.getId() + "]").andExpect(jsonPath("$.status").value("PLANNED"))
                .andExpect(jsonPath("$.dispute.stage").value("RECHECK"));
        // The PM who is only asked does not see who works on it.
        AppUser shihab = person(Role.PROJECT_MANAGER, null);
        dispute(sadia, ticketNo, "ask-pm", "\"pmId\":" + shihab.getId()).andExpect(status().isOk());
        Browser asked = logIn(shihab);
        for (String path : List.of("", "/history", "/tracking")) {
            asked.get("/tickets/" + ticketNo + path).andExpect(status().isOk()).andExpect(content().string(not(containsString(developer.getFullName() + "\""))));
        }
        asked.get("/tickets/" + ticketNo).andExpect(jsonPath("$.assignees").isEmpty());
        dispute(asked, ticketNo, "pm-opinion", "\"owner\":\"CLIENT\",\"text\":\"No\"").andExpect(status().isOk());
        dispute(sadia, ticketNo, "recheck", "\"owner\":\"CLIENT\",\"note\":\"No\"").andExpect(jsonPath("$.status").value("PLANNED"));

        // Both decide that the client solves it: the work at Datasoft stops.
        dispute(datasoftBoss, ticketNo, "proposal", "\"owner\":\"CLIENT\",\"note\":\"The letter shows it\"").andExpect(status().isOk());
        dispute(clientBoss, ticketNo, "proposal/confirm", "").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW")).andExpect(jsonPath("$.dueAt").isEmpty());
        logIn(developer).get("/tickets/" + ticketNo).andExpect(status().isNotFound());
        assertThat(jdbc.sql("SELECT d.state FROM ticket_deadline d JOIN ticket t ON t.id = d.ticket_id WHERE t.ticket_no = ?").param(ticketNo).query(String.class).single()).isEqualTo("CANCELLED");
        // It must not go around in circles.
        act(boss, ticketNo, "send-to-datasoft", "\"productId\":" + product.getId()).andExpect(status().isConflict());
        boss.get("/tickets/" + ticketNo).andExpect(jsonPath("$.availableActions").value(not(hasItem("SEND_TO_DATASOFT"))));
    }

    @Test
    void oneSideProposesAndTheOtherSideAgrees() throws Exception {
        String ticketNo = undecided(false);
        boss.get("/tickets/" + ticketNo).andExpect(jsonPath("$.status").value("RETURNED")).andExpect(jsonPath("$.withNow").value("Both administrators"));
        dispute(clientBoss, ticketNo, "proposal/confirm", "").andExpect(status().isConflict());
        dispute(datasoftBoss, ticketNo, "proposal", "\"owner\":\"DATASOFT\",\"note\":\"Our service sent it twice\"").andExpect(status().isOk());

        // Neither the same person nor a colleague of the same side.
        dispute(datasoftBoss, ticketNo, "proposal/confirm", "").andExpect(status().isForbidden());
        dispute(logIn(person(Role.DATASOFT_ADMIN, null)), ticketNo, "proposal/confirm", "").andExpect(status().isForbidden());
        dispute(boss, ticketNo, "proposal/confirm", "").andExpect(status().isForbidden());
        clientBoss.get("/tickets/" + ticketNo).andExpect(jsonPath("$.dispute.proposedByName").value("Datasoft team"))
                .andExpect(jsonPath("$.availableActions").value(hasItem("DISPUTE_CONFIRM")));

        dispute(clientBoss, ticketNo, "proposal/confirm", "").andExpect(status().isOk()).andExpect(jsonPath("$.dispute.finalOwner").value("DATASOFT"))
                .andExpect(jsonPath("$.status").value("WITH_DATASOFT"));
        assertThat(column(ticketNo, "CONCAT(pm_id, ' ', route)")).isEqualTo(pm.getId() + " DATASOFT_DEV");
        act(sadia, ticketNo, "return", "\"reason\":\"x\",\"fileIds\":[" + upload(sadia, "a.txt") + "]").andExpect(status().isConflict());
    }

    @Test
    void thereIsOnlyOneDisputeAndAcceptingEndsIt() throws Exception {
        String ticketNo = undecided(false);
        act(boss, ticketNo, "disagree", "\"reason\":\"Again\",\"stopsOurBusiness\":false,\"fileIds\":[" + upload(boss, "a.txt") + "]").andExpect(status().isConflict());
        act(boss, ticketNo, "accept-return", "").andExpect(jsonPath("$.status").value("IN_REVIEW")).andExpect(jsonPath("$.dispute.stage").value("RESOLVED"))
                .andExpect(jsonPath("$.dispute.finalOwner").value("CLIENT"));
        dispute(datasoftBoss, ticketNo, "proposal", "\"owner\":\"DATASOFT\",\"note\":\"x\"").andExpect(status().isConflict());
        act(boss, ticketNo, "send-to-datasoft", "\"productId\":" + product.getId()).andExpect(status().isConflict());
    }
}
