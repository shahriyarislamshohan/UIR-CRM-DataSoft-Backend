package com.datasoft.uir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** The rules of 9.3 that are not about one page. */
@ExtendWith(OutputCaptureExtension.class)
class ProtectionTest extends FlowTest {

    @Test
    void everyAnswerHasTheSecurityHeaders() throws Exception {
        for (String path : new String[] {"/api/v1/csrf", "/api/v1/tickets", "/api/v1/unknown"}) {
            mvc.perform(get(path)).andExpect(header().string("X-Content-Type-Options", "nosniff")).andExpect(header().string("X-Frame-Options", "DENY"))
                    .andExpect(header().string("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'"))
                    .andExpect(header().string("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate"))
                    // Browsers ignore it without https, so it is sent only there.
                    .andExpect(header().doesNotExist("Strict-Transport-Security"));
        }
        mvc.perform(get("/api/v1/csrf").secure(true)).andExpect(header().string("Strict-Transport-Security", "max-age=31536000 ; includeSubDomains"));
    }

    /** The number is new for every request, and nobody can choose it. */
    @Test
    void everyRequestHasItsOwnNumber() throws Exception {
        String first = mvc.perform(get("/api/v1/csrf").header("X-Request-Id", "chosen")).andReturn().getResponse().getHeader("X-Request-Id");
        String second = mvc.perform(get("/api/v1/unknown")).andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(first).matches("[0-9a-f-]{13}").isNotEqualTo(second);
        assertThat(second).matches("[0-9a-f-]{13}");
    }

    @Test
    void theLogHasTheNumberOfTheRequest(CapturedOutput output) {
        org.slf4j.MDC.put("request", "0123-abcd");
        try {
            LoggerFactory.getLogger(ProtectionTest.class).warn("A line of the test");
        } finally {
            org.slf4j.MDC.remove("request");
        }
        assertThat(output.getAll().lines().filter(line -> line.contains("A line of the test"))).singleElement().asString().contains("[0123-abcd]");
    }

    private long links(AppUser user) {
        return jdbc.sql("SELECT COUNT(*) FROM outbound_message WHERE recipient = ? AND template = 'PASSWORD_RESET'").param(user.getEmail()).query(Long.class).single();
    }

    @Test
    void theLogHasNoSecrets(CapturedOutput output) throws Exception {
        AppUser user = person(Role.OVERALL_ADMIN, null);
        Browser wrong = new Browser();
        wrong.post("/auth/login", "{\"email\":\"" + user.getEmail() + "\",\"password\":\"Wrong-Secret-77\"}");
        Browser browser = logIn(user);
        String code = codeFor(user.getEmail());
        browser.post("/auth/forgot-password", "{\"email\":\"" + user.getEmail() + "\"}").andExpect(status().is2xxSuccessful());
        // The link is made a moment after the answer (AuthController).
        for (int i = 0; i < 100 && links(user) == 0; i++) {
            Thread.sleep(50);
        }
        String token = linkTokenFor(user.getEmail());
        browser.get("/auth/tokens/" + token);
        browser.post("/auth/login", "{\"email\":\"" + user.getEmail() + "\",\"password\":").andExpect(status().isBadRequest());
        assertThat(output.getAll()).doesNotContain("Wrong-Secret-77", PASSWORD, code, token, browser.session.getValue());
    }
}
