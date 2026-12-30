package com.datasoft.uir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The file backend/openapi.json is the contract with the frontend. After a change of the API, write it again with
 * mvnw test "-Dtest=OpenApiFileTest" "-Dopenapi.write=true" and make the frontend code again with "npm run api".
 */
class OpenApiFileTest extends IntegrationTest {

    private static final Path FILE = Path.of("openapi.json");

    @Autowired
    MockMvc mvc;

    private final JsonMapper json = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT, SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

    @Test
    void theFileIsTheSameAsTheCode() throws Exception {
        String now = json.writeValueAsString(json.treeToValue(api(), Object.class)).replace("\r\n", "\n") + "\n";
        if (Boolean.getBoolean("openapi.write")) {
            Files.writeString(FILE, now);
        }

        assertThat(now).as("openapi.json is old. See the comment of this class").isEqualTo(Files.readString(FILE).replace("\r\n", "\n"));
    }

    /** src/test/resources/api-paths.txt has every method and path of section 8 of the plan. */
    @Test
    void allPathsOfThePlanAreInTheFileAndNoOthers() throws Exception {
        List<String> plan = Files.readAllLines(Path.of("src/test/resources/api-paths.txt")).stream().filter(line -> !line.isBlank()).toList();
        Set<String> code = new TreeSet<>();
        api().path("paths").properties().forEach(path -> path.getValue().propertyNames()
                .forEach(method -> code.add(method.toUpperCase() + " " + path.getKey().replace("/api/v1", ""))));

        assertThat(code).containsExactlyInAnyOrderElementsOf(plan);
    }

    @Test
    void everyRecordHasFieldsAndEveryPathHasTheErrorFormat() throws Exception {
        JsonNode api = api();
        Set<String> empty = api.path("components").path("schemas").properties().stream()
                .filter(schema -> !schema.getValue().has("properties") && !schema.getValue().has("enum") && !schema.getValue().has("allOf"))
                .map(java.util.Map.Entry::getKey).collect(Collectors.toSet());

        assertThat(empty).isEmpty();
        api.path("paths").forEach(path -> path.forEach(operation ->
                assertThat(operation.at("/responses/default/content/application~1problem+json/schema/$ref").asString())
                        .isEqualTo("#/components/schemas/ApiError")));
    }

    /** Developer names may be only in the views of the PM and the Overall Administrator (4.4). */
    @Test
    void onlyThePmAndAdminViewsHaveDevelopers() throws Exception {
        JsonNode schemas = api().path("components").path("schemas");

        assertThat(fields(schemas, "PmTicketView")).contains("assignees");
        assertThat(fields(schemas, "AdminTicketView")).contains("assignees");
        for (String view : List.of("TicketRow", "ClientTicketView", "DatasoftTicketView", "DeveloperTicketView")) {
            assertThat(schemas.path(view).toString()).as(view).isNotEmpty().doesNotContainIgnoringCase("assignee", "developer");
            assertThat(fields(schemas, view)).as(view).isNotEmpty()
                    .noneMatch(field -> field.toLowerCase().contains("assignee") || field.toLowerCase().contains("developer"));
        }
    }

    /** Private fields of one side are not in the records of the other side, also not inside another record (4.4 and 11.2). */
    @Test
    void privateFieldsAreNotInTheViewsOfOthers() throws Exception {
        JsonNode schemas = api().path("components").path("schemas");
        String[] privateOfDatasoft = {"pmOpinionOwner", "pmOpinion", "recheckNote"};
        String[] insideTheClient = {"supervisorName", "internalSolverName", "holdReasonText"};

        assertThat(fields(schemas, "AdminTicketView")).contains(privateOfDatasoft).contains(insideTheClient);
        assertThat(fields(schemas, "ClientTicketView")).contains(insideTheClient).doesNotContain(privateOfDatasoft);
        assertThat(fields(schemas, "DatasoftTicketView")).contains(privateOfDatasoft).doesNotContain(insideTheClient);
        assertThat(fields(schemas, "PmTicketView")).contains(privateOfDatasoft).doesNotContain(insideTheClient);
        assertThat(fields(schemas, "DeveloperTicketView")).contains("myWorkStatus").doesNotContain(insideTheClient)
                .doesNotContain(privateOfDatasoft).doesNotContain("returned", "dispute");
    }

    /** All field names of a record and of the records inside it. */
    private static Set<String> fields(JsonNode schemas, String name) {
        Set<String> found = new TreeSet<>();
        Set<String> seen = new TreeSet<>();
        collect(schemas, schemas.path(name), found, seen);
        return found;
    }

    private static void collect(JsonNode schemas, JsonNode node, Set<String> found, Set<String> seen) {
        node.path("properties").propertyNames().forEach(found::add);
        String ref = node.path("$ref").asString("").replace("#/components/schemas/", "");
        // TicketView is the parent of all views. Its own fields are safe, and its list of children is not a field.
        if (!ref.isEmpty() && !ref.equals("TicketView") && seen.add(ref)) {
            collect(schemas, schemas.path(ref), found, seen);
        }
        node.forEach(child -> collect(schemas, child, found, seen));
    }

    private JsonNode api() throws Exception {
        return json.readTree(mvc.perform(get("/api/openapi")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
    }
}
