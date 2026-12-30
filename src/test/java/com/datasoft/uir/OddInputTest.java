package com.datasoft.uir;

import static org.assertj.core.api.Assertions.assertThat;

import com.datasoft.uir.ticket.TicketFlow;
import com.datasoft.uir.user.Role;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;

/** Sends odd values to every field of every address in openapi.json. UIR may refuse them, but never with a server error, and always in the format of 8.1. */
class OddInputTest extends TicketFlow {

    /** An accepted value can change these for the tests after this one. */
    private static final List<String> SETTINGS = List.of("app_setting", "sla_policy", "working_hours", "role_permission", "holiday");
    private static final List<Object> VALUES = Arrays.asList(null, "", " ", "\u0000", "a\u0000b", "😀😀", "x".repeat(6000), "%_\\'\"--;", "=1+1", 0, -1, Long.MAX_VALUE, 1.5, "2026-02-30",
            "9999-12-31T23:59:59Z", "+1000000-01-01T00:00:00Z", "-0001-01-01", true, List.of(), Arrays.asList((Object) null), List.of(-1), Map.of(), Map.of("a", 1));
    private static final List<String> TEXTS = List.of("", "%00", "abc", "-1", "0", "9223372036854775807", "-9223372036854775808", "99999999999999999999", "2026-02-30", "9999-12-31", "0001-01-01",
            "%F0%9F%98%80", "%25_%27", "x".repeat(3000));

    private final TreeSet<String> problems = new TreeSet<>();
    private final Map<Integer, Integer> answers = new TreeMap<>();
    private JsonNode schemas;
    private Browser admin;
    private String ticketNo;
    private int calls;

    @Test
    void oddValuesNeverBreakTheServer() throws Exception {
        newCompany();
        linkDatasoft();
        ticketNo = submit(logIn(reporter), "Printer");
        JsonNode file = json.readTree(Files.readString(Path.of("openapi.json")));
        schemas = file.path("components").path("schemas");
        Map<String, List<Map<String, Object>>> before = new LinkedHashMap<>();
        SETTINGS.forEach(table -> before.put(table, jdbc.sql("SELECT * FROM " + table).query().listOfRows()));
        try {
            for (Map.Entry<String, JsonNode> path : file.path("paths").properties()) {
                for (Map.Entry<String, JsonNode> one : path.getValue().properties()) {
                    // A new person for each address: an accepted value can log the last one out.
                    admin = logIn(person(Role.OVERALL_ADMIN, null));
                    tryAll(HttpMethod.valueOf(one.getKey().toUpperCase(java.util.Locale.ROOT)), path.getKey(), one.getValue());
                }
            }
        } finally {
            before.forEach(this::putBack);
        }
        assertThat(problems).isEmpty();
        assertThat(calls).as("calls " + answers).isGreaterThan(4000);
        assertThat(answers.keySet()).contains(200, 400, 404);
    }

    private void tryAll(HttpMethod method, String path, JsonNode operation) throws Exception {
        String real = real(path);
        JsonNode schema = operation.path("requestBody").path("content").path("application/json").path("schema");
        Object body = schema.isMissingNode() ? null : good("", schema);
        for (JsonNode parameter : operation.path("parameters")) {
            String name = parameter.path("name").asString();
            for (String text : TEXTS) {
                if (parameter.path("in").asString().equals("query")) {
                    call(method, real + "?" + name + "=" + text, body);
                } else if (!text.isEmpty()) {
                    call(method, real(path.replace("{" + name + "}", text)), body);
                }
            }
        }
        if (body instanceof Map<?, ?> fields) {
            for (Object field : fields.keySet()) {
                for (Object value : VALUES) {
                    Map<Object, Object> changed = new LinkedHashMap<>(fields);
                    changed.put(field, value);
                    call(method, real, changed);
                }
            }
            for (Object whole : List.of(List.of(), "x", Map.of())) {
                call(method, real, whole);
            }
        }
    }

    private void call(HttpMethod method, String path, Object body) throws Exception {
        if (path.contains("/auth/log")) {
            return;
        }
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, URI.create(path));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        MockHttpServletResponse answer = admin.sendSafely(request).andReturn().getResponse();
        calls++;
        answers.merge(answer.getStatus(), 1, Integer::sum);
        if (answer.getStatus() < 400) {
            return;
        }
        // The firewall of Spring refuses such an address before UIR sees it.
        boolean firewall = answer.getStatus() == 400 && (path.contains("/%00") || path.contains("/%25"));
        String text = answer.getContentAsString();
        boolean format = firewall || (text.startsWith("{") && json.readTree(text).hasNonNull("code") && json.readTree(text).path("fieldErrors").isArray());
        if (answer.getStatus() >= 500 || !format) {
            String sent = body == null ? "" : json.writeValueAsString(body);
            problems.add(answer.getStatus() + " " + method + " " + path.substring(0, Math.min(150, path.length())) + " " + sent.substring(0, Math.min(200, sent.length())));
        }
    }

    private String real(String path) {
        return path.replace("{ticketNo}", ticketNo).replace("{channel}", "CLIENT_DATASOFT").replace("{token}", "none")
                .replace("{id}", String.valueOf(path.contains("/clients") ? client.getId() : path.contains("/teams") ? team : reporter.getId())).replaceAll("\\{[^}]+}", "1");
    }

    /** A value that can be accepted, so the odd one next to it is really read. */
    private Object good(String name, JsonNode schema) {
        JsonNode type = schema.has("$ref") ? schemas.path(schema.path("$ref").asString().replaceAll(".*/", "")) : schema;
        if (type.has("enum")) {
            return type.path("enum").get(0).asString();
        }
        return switch (type.path("type").asString("object")) {
            case "array" -> List.of(good(name, type.path("items")));
            case "integer", "number" -> name.equals("expectedVersion") ? version(ticketNo) : 2;
            case "boolean" -> true;
            case "string" -> switch (type.path("format").asString("")) {
                case "date-time" -> "2027-01-05T06:00:00Z";
                case "date" -> "2027-06-01";
                case "uuid" -> java.util.UUID.randomUUID().toString();
                default -> name.toLowerCase(java.util.Locale.ROOT).contains("email") ? "odd" + calls + "@example.com" : name.endsWith("Time") ? "09:00" : "Text " + calls;
            };
            default -> {
                Map<String, Object> fields = new LinkedHashMap<>();
                List<Map.Entry<String, JsonNode>> all = new ArrayList<>(type.path("properties").properties());
                all.forEach(field -> fields.put(field.getKey(), good(field.getKey(), field.getValue())));
                yield fields;
            }
        };
    }

    private void putBack(String table, List<Map<String, Object>> rows) {
        jdbc.sql("DELETE FROM " + table).update();
        for (Map<String, Object> row : rows) {
            String marks = String.join(", ", java.util.Collections.nCopies(row.size(), "?"));
            jdbc.sql("INSERT INTO " + table + " (`" + String.join("`, `", row.keySet()) + "`) VALUES (" + marks + ")").params(new ArrayList<>(row.values())).update();
        }
    }
}
