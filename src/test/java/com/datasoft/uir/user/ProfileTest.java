package com.datasoft.uir.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.FlowTest;
import com.datasoft.uir.client.Client;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

/** The own profile: everyone has one, and nobody can reach the one of somebody else. */
class ProfileTest extends FlowTest {

    private static final String NEW_PASSWORD = "Another-Pass-2";

    private Client client() {
        return save(data -> data.client());
    }

    private String column(AppUser user, String name) {
        return jdbc.sql("SELECT " + name + " FROM app_user WHERE id = ?").param(user.getId()).query(String.class).single();
    }

    private long history(AppUser user, String action) {
        return jdbc.sql("SELECT COUNT(*) FROM audit_log WHERE actor_id = ? AND action = ?").param(user.getId()).param(action).query(Long.class).single();
    }

    private static ResultActions change(Browser browser, String current, String next) throws Exception {
        return browser.write(HttpMethod.PUT, "/me/password", "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next));
    }

    @ParameterizedTest
    @EnumSource(Role.class)
    void everyRoleSeesTheOwnDataAndChangesThePhone(Role role) throws Exception {
        Client client = role.side() == Side.CLIENT ? client() : null;
        AppUser user = person(role, client);
        Browser browser = logIn(user);
        browser.get("/me/profile").andExpect(status().isOk()).andExpect(jsonPath("$.email").value(user.getEmail()))
                .andExpect(jsonPath("$.roleLabel").value(role.label()))
                .andExpect(jsonPath("$.clientName").value(client == null ? nullValue() : org.hamcrest.Matchers.is(client.getName())))
                .andExpect(jsonPath("$.lastLoginAt").isNotEmpty());
        browser.write(HttpMethod.PUT, "/me/profile", "{\"phone\":\" +880 1711-000000 \"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("+880 1711-000000"));
        assertThat(column(user, "phone")).isEqualTo("+880 1711-000000");
        assertThat(history(user, "USER_CHANGED")).isEqualTo(1);
        browser.write(HttpMethod.PUT, "/me/profile", "{\"phone\":\"\"}").andExpect(status().isOk()).andExpect(jsonPath("$.phone").value(nullValue()));
    }

    @Test
    void whatTheAdministratorDecidesCannotBeChangedHere() throws Exception {
        AppUser user = person(Role.ROOT_USER, client());
        AppUser other = person(Role.ROOT_USER, client());
        logIn(user).write(HttpMethod.PUT, "/me/profile",
                "{\"id\":%d,\"phone\":\"123\",\"fullName\":\"Boss\",\"email\":\"boss@example.com\",\"role\":\"OVERALL_ADMIN\",\"clientId\":1}".formatted(other.getId()));
        assertThat(column(user, "role")).isEqualTo("ROOT_USER");
        assertThat(column(user, "email")).isEqualTo(user.getEmail());
        assertThat(column(user, "full_name")).isEqualTo(user.getFullName());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM app_user WHERE id = ? AND phone IS NULL").param(other.getId()).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void aWrongPhoneIsRefused() throws Exception {
        Browser browser = logIn(person(Role.ROOT_USER, client()));
        for (String phone : new String[] {"call me", "<b>1</b>", "1".repeat(31)}) {
            browser.write(HttpMethod.PUT, "/me/profile", "{\"phone\":\"" + phone + "\"}").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("phone"));
        }
    }

    @Test
    void aDeveloperDoesNotLearnTheNameOfAnotherDeveloper() throws Exception {
        for (Role role : new Role[] {Role.DEVELOPER, Role.PROJECT_MANAGER}) {
            AppUser user = person(role, null);
            AppUser backup = person(role, null);
            save(data -> {
                em.find(AppUser.class, user.getId()).setBackupUser(em.find(AppUser.class, backup.getId()));
                return null;
            });
            logIn(user).get("/me/profile").andExpect(jsonPath("$.backupName")
                    .value(role == Role.DEVELOPER ? nullValue() : org.hamcrest.Matchers.is(backup.getFullName())));
        }
    }

    @Test
    void withoutALoginThereIsNoProfile() throws Exception {
        Browser nobody = new Browser();
        nobody.get("/me/profile").andExpect(status().isUnauthorized());
        nobody.write(HttpMethod.PUT, "/me/profile", "{\"phone\":\"1\"}").andExpect(status().isUnauthorized());
        change(nobody, PASSWORD, NEW_PASSWORD).andExpect(status().isUnauthorized());
        nobody.post("/me/logout-others", null).andExpect(status().isUnauthorized());
    }

    @Test
    void aNewPasswordEndsAllOtherSessionsButNotThisOne() throws Exception {
        AppUser user = person(Role.CLIENT_SUPERVISOR, client());
        Browser here = logIn(user);
        Browser phone = logIn(user);
        String oldSession = here.session.getValue();

        change(here, PASSWORD, NEW_PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(user.getId()));

        assertThat(here.session.getValue()).isNotEqualTo(oldSession);
        here.get("/auth/me").andExpect(status().isOk());
        phone.get("/auth/me").andExpect(status().isUnauthorized());
        Browser thief = new Browser();
        thief.session = new jakarta.servlet.http.Cookie("UIR_SESSION", oldSession);
        thief.get("/auth/me").andExpect(status().isUnauthorized());
        assertThat(encoder.matches(NEW_PASSWORD, column(user, "password_hash"))).isTrue();
        assertThat(history(user, "PASSWORD_CHANGED")).isEqualTo(1);
    }

    @Test
    void theOtherDevicesAreLoggedOutButNobodyElse() throws Exception {
        AppUser user = person(Role.ROOT_USER, client());
        Browser here = logIn(user);
        Browser phone = logIn(user);
        Browser someoneElse = logIn(person(Role.ROOT_USER, client()));
        here.post("/me/logout-others", null).andExpect(status().isNoContent());
        here.get("/auth/me").andExpect(status().isOk());
        phone.get("/auth/me").andExpect(status().isUnauthorized());
        someoneElse.get("/auth/me").andExpect(status().isOk());
    }

    @Test
    void aWrongOrWeakPasswordChangesNothing() throws Exception {
        AppUser user = person(Role.ISSUE_ANALYZER, null);
        Browser browser = logIn(user);
        change(browser, "Wrong-Password-1", NEW_PASSWORD).andExpect(status().is(422)).andExpect(jsonPath("$.detail").value("The current password is not right."));
        change(browser, "x".repeat(100), NEW_PASSWORD).andExpect(status().is(422));
        change(browser, PASSWORD, PASSWORD).andExpect(status().is(422));
        change(browser, PASSWORD, "short").andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors[0].field").value("newPassword"));
        assertThat(encoder.matches(PASSWORD, column(user, "password_hash"))).isTrue();
        browser.get("/auth/me").andExpect(status().isOk());
    }

    @Test
    void thePasswordCannotBeGuessedAtAnOpenComputer() throws Exception {
        Browser browser = logIn(person(Role.PROJECT_MANAGER, null));
        for (int i = 0; i < 10; i++) {
            change(browser, "Wrong-Password-" + i, NEW_PASSWORD).andExpect(status().is(422));
        }
        change(browser, PASSWORD, NEW_PASSWORD).andExpect(status().isTooManyRequests());
    }
}
