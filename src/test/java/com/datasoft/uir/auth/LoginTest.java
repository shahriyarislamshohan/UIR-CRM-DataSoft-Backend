package com.datasoft.uir.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.FlowTest;
import com.datasoft.uir.client.Client;
import com.datasoft.uir.common.Secrets;
import com.datasoft.uir.common.audit.AuditLogService;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.notification.Outbox;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;

class LoginTest extends FlowTest {

    @Autowired
    AppUserRepository users;
    @Autowired
    LoginChallengeRepository challenges;
    @Autowired
    CurrentUserService currentUsers;
    @Autowired
    Secrets secrets;
    @Autowired
    SettingsService settings;
    @Autowired
    Outbox emails;
    @Autowired
    AuditLogService audit;
    @Autowired
    PlatformTransactionManager manager;

    private final Browser browser = new Browser();

    private ResultActions password(Browser from, String email, String password) throws Exception {
        return from.post("/auth/login", json.writeValueAsString(new AuthController.LoginRequest(email, password)));
    }

    private String challenge(AppUser user) throws Exception {
        return browser.read(password(browser, user.getEmail(), PASSWORD).andExpect(status().isOk())).path("challengeId").asString();
    }

    private ResultActions code(String challenge, String code) throws Exception {
        return browser.post("/auth/verify", "{\"challengeId\":\"" + challenge + "\",\"code\":\"" + code + "\"}");
    }

    private ResultActions resend(String challenge) throws Exception {
        return browser.post("/auth/resend", "{\"challengeId\":\"" + challenge + "\"}");
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    private int failedCount(AppUser user) {
        return jdbc.sql("SELECT failed_logins FROM app_user WHERE id = ?").param(user.getId()).query(Integer.class).single();
    }

    @Test
    void aPersonLogsInAndOut() throws Exception {
        Client client = save(data -> data.client());
        AppUser user = person(Role.CLIENT_SUPERVISOR, client);
        browser.get("/auth/me").andExpect(status().isUnauthorized());

        JsonNode started = browser.read(password(browser, "not an email", PASSWORD).andExpect(status().isBadRequest()));
        assertThat(started.path("code").asString()).isEqualTo("INVALID_INPUT");
        started = browser.read(password(browser, user.getEmail().toUpperCase(), PASSWORD).andExpect(status().isOk()));
        assertThat(started.path("sentTo").asString()).isEqualTo("p•••@example.com");
        assertThat(started.path("codeMinutes").asInt()).isEqualTo(5);
        browser.get("/auth/me").andExpect(status().isUnauthorized());

        code(started.path("challengeId").asString(), codeFor(user.getEmail())).andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value(user.getFullName()))
                .andExpect(jsonPath("$.role").value("CLIENT_SUPERVISOR"))
                .andExpect(jsonPath("$.roleLabel").value("Client Supervisor"))
                .andExpect(jsonPath("$.clientName").value(client.getName()))
                .andExpect(jsonPath("$.permissions").isNotEmpty())
                .andExpect(jsonPath("$.idleMinutes").value(30))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        browser.get("/auth/me").andExpect(status().isOk());
        assertThat(jdbc.sql("SELECT last_login_at IS NOT NULL FROM app_user WHERE id = ?").param(user.getId()).query(Boolean.class).single()).isTrue();

        Cookie old = browser.session;
        browser.post("/auth/logout", null).andExpect(status().isNoContent());
        assertThat(browser.session).isNull();
        browser.session = old;
        browser.get("/auth/me").andExpect(status().isUnauthorized());
    }

    @Test
    void fiveWrongPasswordsLockTheAccountFor15Minutes() throws Exception {
        AppUser user = person(Role.ISSUE_ANALYZER, null);
        for (int i = 1; i <= 5; i++) {
            password(browser, user.getEmail(), "wrong").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("WRONG_LOGIN"));
            // Really saved, although the login failed.
            assertThat(failedCount(user)).isEqualTo(i % 5);
        }
        // A wrong password does not show that the account is locked. The right one does.
        password(browser, user.getEmail(), "wrong").andExpect(jsonPath("$.code").value("WRONG_LOGIN"));
        password(browser, user.getEmail(), PASSWORD).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"))
                .andExpect(jsonPath("$.title").value("This account is locked for 15 minutes"))
                .andExpect(jsonPath("$.detail").value(
                        "The password was wrong five times. You can log in again at 10:15 am, or reset your password now."));
        outbox.run();
        assertThat(mail.to(user.getEmail())).singleElement().satisfies(sent -> {
            assertThat(sent.subject()).isEqualTo("Your UIR account is locked");
            assertThat(sent.html()).contains("10:15 am");
        });
        assertThat(jdbc.sql("SELECT COUNT(*) FROM audit_log WHERE action = 'ACCOUNT_LOCKED' AND entity_id = ? AND ip_address LIKE '10.1.%'")
                .param(user.getId().toString()).query(Integer.class).single()).isEqualTo(1);

        clock.forward(Duration.ofMinutes(14));
        password(browser, user.getEmail(), PASSWORD).andExpect(jsonPath("$.title").value("This account is locked for 1 minute"));
        clock.forward(Duration.ofMinutes(1));
        password(browser, user.getEmail(), PASSWORD).andExpect(status().isOk());
    }

    @Test
    void wrongPasswordsAtTheSameMomentAreAllCounted() throws Exception {
        AppUser user = person(Role.DEVELOPER, null);
        List<Callable<Object>> tries = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Browser other = new Browser();
            other.get("/csrf");
            tries.add(() -> password(other, user.getEmail(), "wrong"));
        }
        together(tries);
        assertThat(failedCount(user)).isEqualTo(4);
    }

    /** Otherwise the time of many answers at once shows which emails exist. */
    @Test
    void triesAtTheSameMomentWaitForEachOtherAlsoForAnUnknownEmail() throws Exception {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        PasswordEncoder slow = new PasswordEncoder() {
            @Override
            public String encode(CharSequence raw) {
                return "hash";
            }

            @Override
            public boolean matches(CharSequence raw, String hash) {
                most.accumulateAndGet(running.incrementAndGet(), Math::max);
                LockSupport.parkNanos(Duration.ofMillis(100).toNanos());
                running.decrementAndGet();
                return false;
            }
        };
        LoginService service = new LoginService(users, challenges, currentUsers, slow, secrets, settings, emails, audit,
                new TryLimiter(clock), clock, manager);
        Callable<Object> attempt = () -> {
            assertThatThrownBy(() -> service.checkPassword("nobody@example.com", "wrong", "10.0.0.1")).isInstanceOf(ApiException.class);
            return null;
        };
        together(List.of(attempt, attempt, attempt, attempt));
        assertThat(most.get()).isEqualTo(1);
    }

    /** Different people must never block each other. MySQL would lock the space next to a row too, with its normal isolation level. */
    @Test
    void manyPeopleLogInAtTheSameMoment() throws Exception {
        for (int round = 0; round < 4; round++) {
            List<Callable<Object>> logins = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                AppUser user = person(Role.DEVELOPER, null);
                Browser other = new Browser();
                other.get("/csrf");
                logins.add(() -> password(other, user.getEmail(), PASSWORD).andReturn().getResponse().getStatus());
            }
            assertThat(together(logins)).containsOnly(200);
        }
    }

    @Test
    void theSameCodeAtTheSameMomentWorksOnlyOnce() throws Exception {
        AppUser user = person(Role.DEVELOPER, null);
        String challenge = challenge(user);
        String body = "{\"challengeId\":\"" + challenge + "\",\"code\":\"" + codeFor(user.getEmail()) + "\"}";
        List<Callable<Object>> tries = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Browser other = new Browser();
            other.get("/csrf");
            tries.add(() -> other.post("/auth/verify", body).andReturn().getResponse().getStatus());
        }
        assertThat(together(tries)).containsExactlyInAnyOrder(200, 422, 422, 422);
    }

    private static List<Object> together(List<Callable<Object>> work) throws Exception {
        List<Object> results = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(work.size())) {
            for (Future<Object> done : threads.invokeAll(work)) {
                results.add(done.get());
            }
        }
        return results;
    }

    @Test
    void unknownEmailWrongPasswordAndClosedAccountsGetTheSameAnswer() throws Exception {
        AppUser active = person(Role.ROOT_USER, save(data -> data.client()));
        AppUser off = person(Role.ROOT_USER, active.getClient());
        jdbc.sql("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?").param(off.getId()).update();
        AppUser invited = save(data -> data.user(Role.PROJECT_MANAGER, null));
        AppUser companyOff = person(Role.CLIENT_ADMIN, save(data -> data.client()));
        jdbc.sql("UPDATE client SET active = FALSE WHERE id = ?").param(companyOff.getClient().getId()).update();

        List<String> answers = new ArrayList<>();
        answers.add(text(password(browser, active.getEmail(), "wrong")));
        answers.add(text(password(browser, "nobody@example.com", PASSWORD)));
        answers.add(text(password(browser, off.getEmail(), PASSWORD)));
        answers.add(text(password(browser, invited.getEmail(), PASSWORD)));
        answers.add(text(password(browser, companyOff.getEmail(), PASSWORD)));
        // MySQL thinks this is the same address. UIR does not.
        answers.add(text(password(browser, active.getEmail().replace("person", "pérson"), PASSWORD)));
        // The right password with extra letters after the 72 bytes that bcrypt reads.
        answers.add(text(password(browser, active.getEmail(), PASSWORD + "x".repeat(80))));

        assertThat(answers).allMatch(answer -> answer.contains("The email or password is not right. Please try again."));
        assertThat(answers.stream().distinct()).hasSize(1);
    }

    private static String text(ResultActions answer) throws Exception {
        return answer.andReturn().getResponse().getStatus() + answer.andReturn().getResponse().getContentAsString();
    }

    @Test
    void aUsedOldOrWrongCodeIsRefused() throws Exception {
        AppUser user = person(Role.PROJECT_MANAGER, null);
        String first = challenge(user);
        String code = codeFor(user.getEmail());
        code(first, wrong(code)).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("WRONG_CODE"));
        code(first, code).andExpect(status().isOk());
        code(first, code).andExpect(status().is(422));

        String second = challenge(user);
        String secondCode = codeFor(user.getEmail());
        clock.forward(Duration.ofMinutes(5));
        code(second, secondCode).andExpect(status().is(422));

        String third = challenge(user);
        String thirdCode = codeFor(user.getEmail());
        String fourth = challenge(user);
        code(third, thirdCode).andExpect(status().is(422));
        code(fourth, codeFor(user.getEmail())).andExpect(status().isOk());
        code("00000000-0000-0000-0000-000000000000", "123456").andExpect(status().is(422));
    }

    @Test
    void theSixthTryIsRefusedEvenWithTheRightCode() throws Exception {
        AppUser user = person(Role.DATASOFT_ADMIN, null);
        String challenge = challenge(user);
        String code = codeFor(user.getEmail());
        for (int i = 0; i < 5; i++) {
            code(challenge, wrong(code)).andExpect(status().is(422));
        }
        code(challenge, code).andExpect(status().is(422));
    }

    @Test
    void theCodeCanBeSentAgainThreeTimesWith60SecondsBetween() throws Exception {
        AppUser user = person(Role.INTERNAL_SOLVER, save(data -> data.client()));
        String challenge = challenge(user);
        String old = codeFor(user.getEmail());
        resend(challenge).andExpect(status().isTooManyRequests());
        for (int i = 0; i < 3; i++) {
            clock.forward(Duration.ofSeconds(60));
            resend(challenge).andExpect(status().isNoContent());
        }
        String now = codeFor(user.getEmail());
        clock.forward(Duration.ofSeconds(60));
        resend(challenge).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.detail").value(
                "We sent the code 3 more times. Please go back and log in again."));
        if (!old.equals(now)) {
            code(challenge, old).andExpect(status().is(422));
        }
        code(challenge, now).andExpect(status().isOk());
        assertThat(mail.to(user.getEmail())).hasSize(4);
    }

    @Test
    void theCodeIsNeverReadableInTheDatabase() throws Exception {
        AppUser user = person(Role.CLIENT_ADMIN, save(data -> data.client()));
        String challenge = challenge(user);
        String waiting = payload(user);
        String code = codeFor(user.getEmail());

        assertThat(waiting).contains("secret").doesNotContain(code);
        assertThat(payload(user)).doesNotContain("secret", code);
        assertThat(jdbc.sql("SELECT code_hash FROM login_challenge WHERE id = ?").param(challenge).query(String.class).single())
                .hasSize(64).doesNotContain(code);
    }

    private String payload(AppUser user) {
        return jdbc.sql("SELECT payload FROM outbound_message WHERE recipient = ?").param(user.getEmail()).query(String.class).single();
    }

    @Test
    void theSessionIdChangesAtLoginAndTheIdleTimeIsSet() throws Exception {
        AppUser user = person(Role.DEVELOPER, null);
        String first = challenge(user);
        code(first, codeFor(user.getEmail()));
        Cookie before = browser.session;
        assertThat(before.isHttpOnly()).isTrue();
        assertThat(before.getSecure()).isTrue();
        assertThat(before.getAttribute("SameSite")).isEqualTo("Strict");

        String second = challenge(user);
        code(second, codeFor(user.getEmail())).andExpect(status().isOk());

        assertThat(browser.session.getValue()).isNotEqualTo(before.getValue());
        Browser thief = new Browser();
        thief.session = before;
        thief.get("/auth/me").andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("SELECT MAX_INACTIVE_INTERVAL FROM SPRING_SESSION WHERE PRINCIPAL_NAME = ?").param(user.getId().toString())
                .query(Integer.class).single()).isEqualTo(1800);
    }

    @Test
    void aPostWithoutCsrfTokenIsRefused() throws Exception {
        AppUser user = person(Role.DEVELOPER, null);
        Browser open = logIn(user);
        open.send(post("/api/v1/auth/logout")).andExpect(status().isForbidden());
        open.get("/auth/me").andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    }

    @Test
    void aPersonWhoIsTurnedOffIsOutAtOnce() throws Exception {
        AppUser user = person(Role.CLIENT_SUPERVISOR, save(data -> data.client()));
        Browser open = logIn(user);
        open.get("/auth/me").andExpect(status().isOk());

        jdbc.sql("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?").param(user.getId()).update();
        open.get("/auth/me").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("NOT_LOGGED_IN"));

        jdbc.sql("UPDATE app_user SET status = 'ACTIVE' WHERE id = ?").param(user.getId()).update();
        open.get("/auth/me").andExpect(status().isUnauthorized());
    }

    @Test
    void aNewRoleWorksAtOnce() throws Exception {
        AppUser user = person(Role.DEVELOPER, null);
        Browser open = logIn(user);
        jdbc.sql("UPDATE app_user SET role = 'ISSUE_ANALYZER' WHERE id = ?").param(user.getId()).update();
        open.get("/auth/me").andExpect(jsonPath("$.role").value("ISSUE_ANALYZER"));
    }

    /** Every address that sends an email or checks a secret: 10 tries for one account and 100 for one IP address. */
    @ParameterizedTest
    @CsvSource({"login", "verify", "resend", "forgot-password"})
    void tooManyTriesAreStoppedForOneAccountAndForOneAddress(String path) throws Exception {
        AppUser user = person(Role.DEVELOPER, null);
        String challenge = path.equals("verify") || path.equals("resend") ? challenge(user) : "";
        for (int i = 0; i < 10; i++) {
            assertThat(isStopped(new Browser(), path, user.getEmail(), challenge)).as("try " + i).isFalse();
        }
        assertThat(isStopped(new Browser(), path, user.getEmail(), challenge)).isTrue();

        Browser office = new Browser();
        for (int i = 0; i < 100; i++) {
            assertThat(isStopped(office, path, "nobody" + i + "@example.com", UUID.randomUUID().toString())).as("try " + i).isFalse();
        }
        assertThat(isStopped(office, path, "nobody@example.com", UUID.randomUUID().toString())).isTrue();
        clock.forward(Duration.ofMinutes(15));
        assertThat(isStopped(office, path, "nobody@example.com", UUID.randomUUID().toString())).isFalse();
    }

    /** The code has its own rules with the same number 429, so the text decides. */
    private boolean isStopped(Browser from, String path, String email, String challenge) throws Exception {
        String body = switch (path) {
            case "login" -> "{\"email\":\"" + email + "\",\"password\":\"wrong\"}";
            case "verify" -> "{\"challengeId\":\"" + challenge + "\",\"code\":\"000000\"}";
            case "resend" -> "{\"challengeId\":\"" + challenge + "\"}";
            default -> "{\"email\":\"" + email + "\"}";
        };
        String answer = from.post("/auth/" + path, body).andReturn().getResponse().getContentAsString();
        assertThat(answer).doesNotContain("INVALID_INPUT", "SERVER_ERROR");
        return answer.contains("Please wait 15 minutes");
    }

    @Test
    void tooManyTriesAreStoppedForKnownAndUnknownEmails() throws Exception {
        for (String email : List.of(person(Role.DEVELOPER, null).getEmail(), "nobody-" + System.nanoTime() + "@example.com")) {
            for (int i = 0; i < 10; i++) {
                password(new Browser(), email, "wrong").andExpect(status().isUnauthorized());
            }
            password(new Browser(), email, "wrong").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("TOO_MANY_TRIES"));
        }
        Browser office = new Browser();
        for (int i = 0; i < 100; i++) {
            office.get("/auth/tokens/none" + i).andExpect(status().isOk());
        }
        office.get("/auth/tokens/none").andExpect(status().isTooManyRequests());
        clock.forward(Duration.ofMinutes(15));
        office.get("/auth/tokens/none").andExpect(status().isOk());
    }
}
