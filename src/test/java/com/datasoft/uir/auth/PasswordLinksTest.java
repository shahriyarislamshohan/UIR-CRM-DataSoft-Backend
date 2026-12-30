package com.datasoft.uir.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.FlowTest;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

class PasswordLinksTest extends FlowTest {

    private static final String NEW_PASSWORD = "Another-Pass-2";

    @Autowired
    PasswordLinks links;
    @Autowired
    FirstAdmin firstAdmin;

    private final Browser browser = new Browser();

    private String invite(AppUser user) {
        save(data -> {
            links.send(em.find(AppUser.class, user.getId()));
            return null;
        });
        return linkTokenFor(user.getEmail());
    }

    private ResultActions setPassword(String token, String password) throws Exception {
        return browser.post("/auth/tokens/" + token + "/password", "{\"password\":\"" + password + "\"}");
    }

    private void forgot(String email) throws Exception {
        browser.post("/auth/forgot-password", "{\"email\":\"" + email + "\"}").andExpect(status().isNoContent()).andExpect(content().string(""));
    }

    private int waiting(String email) {
        return jdbc.sql("SELECT COUNT(*) FROM outbound_message WHERE recipient = ?").param(email).query(Integer.class).single();
    }

    private static void waitFor(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 100 && !done.getAsBoolean(); i++) {
            Thread.sleep(50);
        }
        assertThat(done.getAsBoolean()).isTrue();
    }

    private String statusOf(AppUser user) {
        return jdbc.sql("SELECT status FROM app_user WHERE id = ?").param(user.getId()).query(String.class).single();
    }

    private long versionOf(AppUser user) {
        return jdbc.sql("SELECT version FROM app_user WHERE id = ?").param(user.getId()).query(Long.class).single();
    }

    @Test
    void aNewPersonSetsAPasswordAndLogsIn() throws Exception {
        AppUser user = save(data -> data.user(Role.ISSUE_ANALYZER, null));
        String token = invite(user);
        assertThat(mail.to(user.getEmail()).getFirst().html()).contains("http://localhost:14270/set-password/" + token, "72");
        assertThat(jdbc.sql("SELECT token_hash FROM user_token WHERE user_id = ?").param(user.getId()).query(String.class).single()).isNotEqualTo(token);
        browser.get("/auth/tokens/" + token).andExpect(jsonPath("$.usable").value(true)).andExpect(jsonPath("$.purpose").value("INVITE"));

        long version = versionOf(user);
        setPassword(token, PASSWORD).andExpect(status().isNoContent());

        assertThat(statusOf(user)).isEqualTo("ACTIVE");
        // An administrator who has this person open can still save.
        assertThat(versionOf(user)).isEqualTo(version);
        logIn(user).get("/auth/me").andExpect(status().isOk());
        browser.get("/auth/tokens/" + token).andExpect(jsonPath("$.usable").value(false));
        setPassword(token, NEW_PASSWORD).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("LINK_EXPIRED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Short-1", "no-capital-letter-1", "No-Number-Here", "Long-1-long-1-long-1-long-1-long-1-long-1-long-1-long-1-long-1-long-1-long-1"})
    void aWeakPasswordIsRefusedAtTheField(String password) throws Exception {
        AppUser user = save(data -> data.user(Role.DEVELOPER, null));
        setPassword(invite(user), password).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("password")).andExpect(jsonPath("$.fieldErrors[0].message").isNotEmpty());
        assertThat(statusOf(user)).isEqualTo("INVITED");
    }

    @Test
    void aNewPasswordEndsAllSessionsAndLinksAndOpensALockedAccount() throws Exception {
        AppUser user = person(Role.PROJECT_MANAGER, null);
        Browser office = logIn(user);
        Browser phone = logIn(user);
        forgot(user.getEmail());
        waitFor(() -> waiting(user.getEmail()) == 3);
        String other = linkTokenFor(user.getEmail());
        forgot(user.getEmail());
        waitFor(() -> waiting(user.getEmail()) == 4);
        String token = linkTokenFor(user.getEmail());
        assertThat(token).isNotEqualTo(other);
        jdbc.sql("UPDATE app_user SET locked_until = '2027-01-01', failed_logins = 3 WHERE id = ?").param(user.getId()).update();

        setPassword(token, NEW_PASSWORD).andExpect(status().isNoContent());

        office.get("/auth/me").andExpect(status().isUnauthorized());
        phone.get("/auth/me").andExpect(status().isUnauthorized());
        browser.get("/auth/tokens/" + other).andExpect(jsonPath("$.usable").value(false));
        browser.post("/auth/login", "{\"email\":\"" + user.getEmail() + "\",\"password\":\"" + PASSWORD + "\"}").andExpect(status().isUnauthorized());
        browser.post("/auth/login", "{\"email\":\"" + user.getEmail() + "\",\"password\":\"" + NEW_PASSWORD + "\"}").andExpect(status().isOk());
    }

    @Test
    void afterTooManyWrongTriesTheNewPasswordWorksAtOnce() throws Exception {
        AppUser user = person(Role.CLIENT_ADMIN, save(data -> data.client()));
        for (int i = 0; i < 10; i++) {
            login(user, "wrong").andExpect(status().isUnauthorized());
        }
        login(user, PASSWORD).andExpect(status().isTooManyRequests());
        forgot(user.getEmail());
        // The first email says that the account is locked.
        waitFor(() -> waiting(user.getEmail()) == 2);

        setPassword(linkTokenFor(user.getEmail()), NEW_PASSWORD).andExpect(status().isNoContent());

        login(user, NEW_PASSWORD).andExpect(status().isOk());
    }

    /** A login can finish at the same moment as the password change, just after all sessions were ended. */
    @Test
    void aSessionThatWasMadeWithTheOldPasswordIsOver() throws Exception {
        AppUser user = person(Role.DEVELOPER, null);
        Browser thief = logIn(user);
        thief.get("/auth/me").andExpect(status().isOk());
        jdbc.sql("UPDATE app_user SET password_hash = ? WHERE id = ?").params(encoder.encode(NEW_PASSWORD), user.getId()).update();
        thief.get("/auth/me").andExpect(status().isUnauthorized());
    }

    private ResultActions login(AppUser user, String password) throws Exception {
        return browser.post("/auth/login", "{\"email\":\"" + user.getEmail() + "\",\"password\":\"" + password + "\"}");
    }

    @Test
    void forgotPasswordNeverShowsWhoHasAnAccount() throws Exception {
        AppUser known = person(Role.DEVELOPER, null);
        AppUser off = person(Role.DEVELOPER, null);
        jdbc.sql("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?").param(off.getId()).update();
        forgot("nobody@example.com");
        forgot(off.getEmail());
        forgot(known.getEmail().toUpperCase());

        waitFor(() -> waiting(known.getEmail()) == 1);
        assertThat(waiting("nobody@example.com")).isZero();
        assertThat(waiting(off.getEmail())).isZero();
        linkTokenFor(known.getEmail());
        assertThat(mail.to(known.getEmail()).getFirst().html()).contains("30");
    }

    @Test
    void anOldLinkCanAskForANewOne() throws Exception {
        AppUser user = save(data -> data.user(Role.CLIENT_ADMIN, data.client()));
        String old = invite(user);
        clock.forward(Duration.ofHours(72));
        browser.get("/auth/tokens/" + old).andExpect(jsonPath("$.usable").value(false));
        setPassword(old, PASSWORD).andExpect(status().is(422));

        browser.post("/auth/tokens/" + old + "/renew", null).andExpect(status().isNoContent()).andExpect(content().string(""));
        String token = linkTokenFor(user.getEmail());
        assertThat(token).isNotEqualTo(old);
        setPassword(token, PASSWORD).andExpect(status().isNoContent());

        browser.post("/auth/tokens/unknown/renew", null).andExpect(status().isNoContent());
        browser.get("/auth/tokens/unknown").andExpect(status().isOk()).andExpect(jsonPath("$.usable").value(false));
    }

    @Test
    void aLinkOfSomeoneWhoIsTurnedOffDoesNotWork() throws Exception {
        AppUser user = save(data -> data.user(Role.DEVELOPER, null));
        String token = invite(user);
        jdbc.sql("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?").param(user.getId()).update();
        setPassword(token, PASSWORD).andExpect(status().is(422));
        assertThat(statusOf(user)).isEqualTo("DEACTIVATED");
    }

    @Test
    @Transactional
    void theFirstOverallAdministratorIsInvitedOnlyOnce() {
        jdbc.sql("UPDATE app_user SET status = 'DEACTIVATED' WHERE role = 'OVERALL_ADMIN'").update();
        firstAdmin.invite("first-admin@example.com");
        firstAdmin.invite("second-admin@example.com");
        em.flush();

        assertThat(jdbc.sql("SELECT CONCAT(email, ' ', status) FROM app_user WHERE role = 'OVERALL_ADMIN' AND status <> 'DEACTIVATED'")
                .query(String.class).list()).containsExactly("first-admin@example.com " + UserStatus.INVITED);
        assertThat(waiting("first-admin@example.com")).isEqualTo(1);
        assertThat(waiting("second-admin@example.com")).isZero();
    }
}
