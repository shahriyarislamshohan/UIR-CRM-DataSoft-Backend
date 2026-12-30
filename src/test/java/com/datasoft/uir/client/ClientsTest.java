package com.datasoft.uir.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.FlowTest;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.util.Base64;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

class ClientsTest extends FlowTest {

    private static final byte[] PNG = Base64.getDecoder()
            .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");

    private Browser overall;
    private Browser datasoft;
    private String tag;

    @BeforeEach
    void logInAdministrators() throws Exception {
        overall = logIn(person(Role.OVERALL_ADMIN, null));
        datasoft = logIn(person(Role.DATASOFT_ADMIN, null));
        tag = String.valueOf(System.nanoTime());
    }

    private long product(String name) throws Exception {
        return overall.read(overall.post("/products", "{\"name\":\"" + name + tag + "\"}").andExpect(status().isOk())).path("id").asLong();
    }

    /** A client with one supported product and "Office equipment". */
    private long addClient(long productId) throws Exception {
        return overall.read(overall.post("/clients", """
                {"name":"Shapla Finance %s","businessType":"Bank","contactEmail":"info@example.com","productIds":[%d],"ownItems":["Office equipment"],
                 "firstAdmin":{"fullName":"Nabila Rahman","email":"nabila%s@example.com"}}""".formatted(tag, productId, tag)).andExpect(status().isOk()))
                .path("id").asLong();
    }

    private JsonNode productsOf(long clientId) throws Exception {
        return datasoft.read(datasoft.get("/clients/" + clientId + "/products").andExpect(status().isOk())).path("items");
    }

    private ResultActions missing(long clientId, String... texts) throws Exception {
        return datasoft.get("/clients/" + clientId + "/readiness").andExpect(status().isOk())
                .andExpect(jsonPath("$.ready").value(texts.length == 0))
                .andExpect(texts.length == 0 ? jsonPath("$.missing").isEmpty() : jsonPath("$.missing", Matchers.contains(texts)));
    }

    private static String expecting(long version, String team) {
        return team.replaceFirst("\\{", "{\"expectedVersion\":" + version + ",");
    }

    private static String team(long clientId, String name, Long analyzerId, Long pmId, String developers, String products) {
        return "{\"clientId\":%d,\"name\":\"%s\",\"analyzerId\":%s,\"pmId\":%s,\"developerIds\":[%s],\"clientProductIds\":[%s],\"active\":true}"
                .formatted(clientId, name, analyzerId, pmId, developers, products);
    }

    @Test
    void aNewClientIsReadyWhenAnalyzerTeamAndPmAreLinked() throws Exception {
        long client = addClient(product("Statements"));
        assertThat(linkTokenFor("nabila" + tag + "@example.com")).isNotEmpty();
        JsonNode products = productsOf(client);
        assertThat(products.get(0).path("supported").asBoolean()).isFalse();
        long statements = products.get(1).path("id").asLong();
        missing(client, "an Analyzer", "a team", "a PM");

        AppUser analyzer = person(Role.ISSUE_ANALYZER, null);
        datasoft.write(HttpMethod.PUT, "/clients/" + client + "/analyzers", "{\"primaryAnalyzerId\":%d,\"otherAnalyzerIds\":[]}".formatted(analyzer.getId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mainAnalyzer.fullName").value(analyzer.getFullName()));
        missing(client, "a team", "a PM");

        long team = datasoft.read(datasoft.post("/teams", team(client, "Team", null, null, "", "" + statements)).andExpect(status().isOk())).path("id").asLong();
        missing(client, "a PM");

        AppUser pm = person(Role.PROJECT_MANAGER, null);
        AppUser developer = person(Role.DEVELOPER, null);
        datasoft.write(HttpMethod.PUT, "/teams/" + team,
                expecting(0, team(client, "Team", null, pm.getId(), "" + developer.getId(), "" + statements))).andExpect(status().isOk())
                .andExpect(jsonPath("$.pm.fullName").value(pm.getFullName())).andExpect(jsonPath("$.developers.length()").value(1))
                .andExpect(jsonPath("$.analyzer.fullName").value(analyzer.getFullName()));
        missing(client);
        overall.get("/clients?q=" + tag).andExpect(jsonPath("$.items[0].ready").value(true)).andExpect(jsonPath("$.items[0].products.length()").value(1))
                .andExpect(jsonPath("$.items[0].projectManagers[0]").value(pm.getFullName()))
                .andExpect(jsonPath("$.items[0].administrators[0]").value("Nabila Rahman"));

        // People who are turned off cannot receive tickets.
        datasoft.post("/users/" + pm.getId() + "/deactivate", "{}").andExpect(status().isNoContent());
        datasoft.post("/users/" + analyzer.getId() + "/deactivate", "{}").andExpect(status().isNoContent());
        missing(client, "an Analyzer", "a PM");
        datasoft.get("/teams/" + team).andExpect(jsonPath("$.pm").isEmpty()).andExpect(jsonPath("$.analyzer").isEmpty());
    }

    @Test
    void aProductBelongsToOneTeam() throws Exception {
        long client = addClient(product("Statements"));
        long office = productsOf(client).get(0).path("id").asLong();
        long statements = productsOf(client).get(1).path("id").asLong();
        AppUser analyzer = person(Role.ISSUE_ANALYZER, null);
        long first = datasoft.read(datasoft.post("/teams", team(client, "First", analyzer.getId(), null, "", "" + statements)).andExpect(status().isOk())).path("id").asLong();
        datasoft.get("/clients/" + client + "/readiness").andExpect(jsonPath("$.mainAnalyzer.id").value(analyzer.getId()));

        datasoft.post("/teams", team(client, "Second", null, null, "", "" + statements)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_HAS_TEAM"));
        datasoft.post("/teams", team(client, "Second", null, null, "", "" + office)).andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_SUPPORTED"));
        datasoft.post("/teams", team(client, "first", null, null, "", "")).andExpect(status().is(422));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM project_team WHERE client_id = ?").param(client).query(Integer.class).single()).isEqualTo(1);

        // A closed team gives its products free.
        datasoft.write(HttpMethod.PUT, "/teams/" + first, expecting(0, team(client, "First", null, null, "", "" + statements).replace("true", "false"))).andExpect(status().isOk());
        datasoft.post("/teams", team(client, "Second", null, null, "", "" + statements)).andExpect(status().isOk());
    }

    @Test
    void aTeamTakesOnlyTheRightPeopleAndProducts() throws Exception {
        long client = addClient(product("Statements"));
        long other = save(data -> data.client()).getId();
        AppUser developer = person(Role.DEVELOPER, null);
        long statements = productsOf(client).get(1).path("id").asLong();
        datasoft.post("/teams", team(client, "T", null, developer.getId(), "", "")).andExpect(status().is(422));
        datasoft.post("/teams", team(client, "T", null, null, "" + person(Role.PROJECT_MANAGER, null).getId(), "")).andExpect(status().is(422));
        datasoft.post("/teams", team(client, "T", developer.getId(), null, "", "")).andExpect(status().is(422));
        datasoft.post("/teams", team(other, "T", null, null, "", "" + statements)).andExpect(status().is(422));
        datasoft.write(HttpMethod.PUT, "/clients/" + client + "/analyzers", "{\"primaryAnalyzerId\":%d,\"otherAnalyzerIds\":[]}".formatted(developer.getId()))
                .andExpect(status().is(422));
    }

    /** Two people have the same team open. The second one must not undo the work of the first one. */
    @Test
    void anOldCopyOfATeamIsNotSaved() throws Exception {
        long client = addClient(product("Statements"));
        long statements = productsOf(client).get(1).path("id").asLong();
        long developer = person(Role.DEVELOPER, null).getId();
        long team = datasoft.read(datasoft.post("/teams", team(client, "T", null, null, "", "" + statements))).path("id").asLong();
        String path = "/teams/" + team;
        long now = datasoft.read(datasoft.write(HttpMethod.PUT, path, expecting(0, team(client, "T", null, null, "" + developer, "" + statements)))
                .andExpect(status().isOk())).path("version").asLong();
        datasoft.write(HttpMethod.PUT, path, expecting(0, team(client, "T", null, null, "", ""))).andExpect(status().isConflict());
        datasoft.write(HttpMethod.PUT, path, team(client, "T", null, null, "", "")).andExpect(status().isConflict());

        // Only the PM changes. Everything else stays.
        long pm = person(Role.PROJECT_MANAGER, null).getId();
        datasoft.write(HttpMethod.PUT, path, "{\"expectedVersion\":%d,\"clientId\":%d,\"name\":\"T\",\"pmId\":%d,\"active\":true}".formatted(now, client, pm))
                .andExpect(status().isOk()).andExpect(jsonPath("$.developers[0].id").value(developer)).andExpect(jsonPath("$.products.length()").value(1));
    }

    /** The right is enough. The role does not have to be Overall Administrator. */
    @Test
    void whoMayAddClientsMayAlsoInviteTheirAdministrator() throws Exception {
        jdbc.sql("INSERT INTO role_permission (role, permission_code) VALUES ('ISSUE_ANALYZER', 'CLIENT_MANAGE')").update();
        try {
            logIn(person(Role.ISSUE_ANALYZER, null)).post("/clients", """
                    {"name":"Client %s","firstAdmin":{"fullName":"Nabila Rahman","email":"nabila%s@example.com"}}""".formatted(tag, tag)).andExpect(status().isOk());
        } finally {
            jdbc.sql("DELETE FROM role_permission WHERE role = 'ISSUE_ANALYZER' AND permission_code = 'CLIENT_MANAGE'").update();
        }
    }

    @Test
    void theDatasoftAdministratorReadsClientsButCannotAddOrChangeThem() throws Exception {
        long client = addClient(product("Statements"));
        datasoft.get("/clients?q=" + tag).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        datasoft.get("/clients/" + client).andExpect(status().isForbidden());
        datasoft.post("/clients", "{\"name\":\"X\"}").andExpect(status().isForbidden());
        datasoft.post("/clients/" + client + "/products", "{\"name\":\"X\"}").andExpect(status().isForbidden());
        datasoft.post("/products", "{\"name\":\"X\"}").andExpect(status().isForbidden());
    }

    @Test
    void aClientThatIsTurnedOffStopsAllItsPeople() throws Exception {
        Client client = save(data -> data.client());
        Browser person = logIn(person(Role.CLIENT_ADMIN, client));
        overall.write(HttpMethod.PUT, "/clients/" + client.getId(), "{\"code\":\"%s\",\"name\":\"%s\",\"active\":false}".formatted(client.getCode(), client.getName()))
                .andExpect(status().isOk());
        person.get("/users").andExpect(status().isUnauthorized());
        overall.post("/clients", "{\"name\":\"%s\"}".formatted(client.getName())).andExpect(status().is(422));
        overall.post("/clients/" + client.getId() + "/first-admin", "{\"fullName\":\"X\",\"email\":\"x%s@example.com\"}".formatted(tag)).andExpect(status().is(422));
    }

    @Test
    void aLogoIsASmallPicture() throws Exception {
        long client = save(data -> data.client()).getId();
        overall.get("/clients/" + client + "/logo").andExpect(status().isNotFound());
        // The name and the type that the browser sends are not trusted.
        overall.upload("/clients/" + client + "/logo", new MockMultipartFile("file", "logo.png", "image/png", "<svg onload='alert(1)'/>".getBytes()))
                .andExpect(status().isUnsupportedMediaType());
        overall.upload("/clients/" + client + "/logo", new MockMultipartFile("file", "logo.png", "image/png", new byte[1_000_001])).andExpect(status().is(413));
        overall.upload("/clients/" + client + "/logo", new MockMultipartFile("file", "../../logo.png", "text/html", PNG)).andExpect(status().isNoContent());
        datasoft.get("/clients/" + client + "/logo").andExpect(status().isOk()).andExpect(content().contentType("image/png")).andExpect(content().bytes(PNG))
                .andExpect(header().string("X-Content-Type-Options", "nosniff")).andExpect(header().string("Content-Disposition", "attachment"));
        logIn(person(Role.CLIENT_ADMIN, save(data -> data.client()))).get("/clients/" + client + "/logo").andExpect(status().isForbidden());
    }
}
