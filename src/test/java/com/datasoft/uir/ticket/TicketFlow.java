package com.datasoft.uir.ticket;

import com.datasoft.uir.FlowTest;
import com.datasoft.uir.client.Client;
import com.datasoft.uir.client.ClientProduct;
import com.datasoft.uir.client.Product;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/** Base of the ticket tests: one company with a person for every client role, and a supported product. */
public abstract class TicketFlow extends FlowTest {

    protected Client client;
    protected ClientProduct product;
    protected AppUser reporter;
    protected AppUser supervisor;
    protected AppUser solver;
    protected AppUser clientAdmin;

    protected void newCompany() {
        client = save(data -> data.client());
        product = save(data -> {
            Product supported = new Product();
            supported.setName("Product " + System.nanoTime());
            em.persist(supported);
            ClientProduct row = new ClientProduct();
            row.setClient(em.getReference(Client.class, client.getId()));
            row.setProduct(supported);
            row.setName("Branch portal");
            em.persist(row);
            return row;
        });
        supervisor = person(Role.CLIENT_SUPERVISOR, client);
        reporter = person(Role.ROOT_USER, client);
        solver = person(Role.INTERNAL_SOLVER, client);
        clientAdmin = person(Role.CLIENT_ADMIN, client);
        jdbc.sql("UPDATE app_user SET supervisor_id = ? WHERE id = ?").params(supervisor.getId(), reporter.getId()).update();
    }

    protected AppUser analyzer;
    protected AppUser pm;
    protected AppUser developer;
    protected AppUser datasoftAdmin;
    protected long team;

    /** People of Datasoft who work for this company, so it can send tickets. */
    protected void linkDatasoft() {
        analyzer = person(Role.ISSUE_ANALYZER, null);
        pm = person(Role.PROJECT_MANAGER, null);
        developer = person(Role.DEVELOPER, null);
        datasoftAdmin = person(Role.DATASOFT_ADMIN, null);
        jdbc.sql("INSERT INTO client_analyzer (client_id, analyzer_id, is_primary) VALUES (?, ?, TRUE)").params(client.getId(), analyzer.getId()).update();
        jdbc.sql("INSERT INTO project_team (client_id, name, pm_id) VALUES (?, 'Team', ?)").params(client.getId(), pm.getId()).update();
        team = jdbc.sql("SELECT id FROM project_team WHERE client_id = ?").param(client.getId()).query(Long.class).single();
        jdbc.sql("INSERT INTO team_member (team_id, developer_id) VALUES (?, ?)").params(team, developer.getId()).update();
        jdbc.sql("INSERT INTO team_product (client_product_id, team_id, client_id) VALUES (?, ?, ?)").params(product.getId(), team, client.getId()).update();
    }

    protected long upload(Browser browser, String name) throws Exception {
        return browser.read(browser.upload("/files", new MockMultipartFile("file", name, null, ("Content of " + name).getBytes()))).path("id").asLong();
    }

    protected String newTicketBody(String title, String more) {
        return "{\"productId\":%d,\"title\":\"%s\",\"description\":\"The page stays white\",\"urgency\":\"HIGH\"%s}".formatted(product.getId(), title, more);
    }

    protected String submit(Browser root, String title) throws Exception {
        return root.read(root.post("/tickets", newTicketBody(title, ""))).path("ticketNo").asString();
    }

    protected interface Work {
        void run() throws Exception;
    }

    /** Parts that do not depend on each other, a few at the same time. Every person needs an own browser. The first problem ends the test. */
    protected static void together(List<Work> parts) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            List<Future<?>> all = parts.stream().<Future<?>>map(part -> threads.submit(() -> {
                part.run();
                return null;
            })).toList();
            for (Future<?> one : all) {
                one.get();
            }
        }
    }

    protected long version(String ticketNo) {
        return jdbc.sql("SELECT version FROM ticket WHERE ticket_no = ?").param(ticketNo).query(Long.class).single();
    }

    /** fields: the other parts of the request, for example "\"note\":\"x\"", or an empty text. */
    protected ResultActions act(Browser browser, String ticketNo, String action, String fields) throws Exception {
        return browser.post("/tickets/" + ticketNo + "/actions/" + action,
                "{\"expectedVersion\":" + version(ticketNo) + (fields.isEmpty() ? "" : "," + fields) + "}");
    }

    protected JsonNode ticket(Browser browser, String ticketNo) throws Exception {
        return browser.read(browser.get("/tickets/" + ticketNo));
    }

    protected String column(String ticketNo, String column) {
        return jdbc.sql("SELECT " + column + " FROM ticket WHERE ticket_no = ?").param(ticketNo).query(String.class).optional().orElse(null);
    }
}
