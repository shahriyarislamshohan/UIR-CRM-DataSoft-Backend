package com.datasoft.uir;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.datasoft.uir.client.Client;
import com.datasoft.uir.notification.OutboxJob;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Base class of tests that use the API like a browser: real cookies, real CSRF token, real commits, own clock and own mailbox. */
@Import(FlowTest.Doubles.class)
public abstract class FlowTest extends IntegrationTest {

    public static final String PASSWORD = "Good-Password-1";
    private static final AtomicInteger NUMBER = new AtomicInteger();
    private static String hash;

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected TestClock clock;
    @Autowired
    protected TestMail mail;
    @Autowired
    protected OutboxJob outbox;
    @Autowired
    protected JdbcClient jdbc;
    @Autowired
    protected EntityManager em;
    @Autowired
    protected PasswordEncoder encoder;
    @Autowired
    PlatformTransactionManager transactions;
    protected final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void startAgain() {
        clock.reset();
        mail.setBroken(false);
        mail.setBroken(null);
    }

    protected <T> T save(Function<TestData, T> work) {
        return new TransactionTemplate(transactions).execute(status -> work.apply(new TestData(em)));
    }

    /** An active person with PASSWORD. client is null for Datasoft people. */
    protected AppUser person(Role role, Client client) {
        if (hash == null) {
            hash = encoder.encode(PASSWORD);
        }
        return save(data -> {
            AppUser user = data.user(role, client);
            user.setStatus(UserStatus.ACTIVE);
            user.setPasswordHash(hash);
            return user;
        });
    }

    protected Browser logIn(AppUser user) throws Exception {
        Browser browser = new Browser();
        String id = browser.read(browser.post("/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(user.getEmail(), PASSWORD)))
                .path("challengeId").asString();
        browser.post("/auth/verify", "{\"challengeId\":\"%s\",\"code\":\"%s\"}".formatted(id, codeFor(user.getEmail())));
        return browser;
    }

    /** Sends the waiting emails and reads the newest code. */
    protected String codeFor(String email) {
        return lastMatch(email, Pattern.compile(">(\\d{6})<"));
    }

    protected String linkTokenFor(String email) {
        return lastMatch(email, Pattern.compile("/set-password/([\\w-]+)"));
    }

    private String lastMatch(String email, Pattern pattern) {
        // The job sends only some emails in one run, and other tests can leave many.
        for (int run = 0; run < 10; run++) {
            outbox.run();
        }
        List<TestMail.Mail> mails = mail.to(email);
        for (int i = mails.size() - 1; i >= 0; i--) {
            Matcher matcher = pattern.matcher(mails.get(i).html());
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        throw new AssertionError("No fitting email for " + email);
    }

    /** One browser with its own cookies and its own address. */
    protected class Browser {

        private final String ip = "10.1.%d.%d".formatted(NUMBER.incrementAndGet() / 250, NUMBER.get() % 250 + 1);
        public Cookie session;
        private Cookie csrf;

        public Browser() {
        }

        public ResultActions get(String path) throws Exception {
            return send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1" + path));
        }

        public ResultActions post(String path, String body) throws Exception {
            return write(HttpMethod.POST, path, body);
        }

        public ResultActions write(HttpMethod method, String path, String body) throws Exception {
            if (csrf == null) {
                get("/csrf");
            }
            MockHttpServletRequestBuilder request = request(method, "/api/v1" + path).header("X-XSRF-TOKEN", csrf.getValue());
            if (body != null) {
                request.contentType(MediaType.APPLICATION_JSON).content(body);
            }
            return send(request);
        }

        public ResultActions upload(String path, MockMultipartFile file) throws Exception {
            if (csrf == null) {
                get("/csrf");
            }
            return send(multipart("/api/v1" + path).file(file).header("X-XSRF-TOKEN", csrf.getValue()));
        }

        public ResultActions send(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
            if (session != null) {
                request.cookie(session);
            }
            if (csrf != null) {
                request.cookie(csrf);
            }
            ResultActions answer = mvc.perform(request.with(raw -> {
                raw.setRemoteAddr(ip);
                return raw;
            }));
            session = keep(session, answer.andReturn().getResponse().getCookie("UIR_SESSION"));
            csrf = keep(csrf, answer.andReturn().getResponse().getCookie("XSRF-TOKEN"));
            return answer;
        }

        /** With the CSRF token, for a request that a test makes itself. */
        public ResultActions sendSafely(MockHttpServletRequestBuilder request) throws Exception {
            if (csrf == null) {
                get("/csrf");
            }
            return send(request.header("X-XSRF-TOKEN", csrf.getValue()));
        }

        public JsonNode read(ResultActions answer) throws Exception {
            return json.readTree(answer.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        }

        private static Cookie keep(Cookie old, Cookie sent) {
            if (sent == null) {
                return old;
            }
            return sent.getMaxAge() == 0 ? null : sent;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Doubles {

        @Bean
        @Primary
        TestClock testClock() {
            return new TestClock();
        }

        @Bean
        @Primary
        TestMail testMail() {
            return new TestMail();
        }
    }
}
