package com.datasoft.uir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

class HealthTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void healthIsPublicAndShowsNoDetails() throws Exception {
        mvc.perform(get("/api/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"UP\"}"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).doesNotContain("MySQL", "components"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/actuator", "/api/actuator/env", "/actuator/health", "/api/v1/unknown", "/login", "/"})
    void everythingElseIsClosed(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().is4xxClientError());
    }

    @Test
    void aRefusedRequestMakesNoSession() throws Exception {
        int before = sessions();

        mvc.perform(get("/api/v1/unknown")).andExpect(cookie().doesNotExist("UIR_SESSION"));

        assertThat(sessions()).isEqualTo(before);
    }

    private int sessions() {
        return jdbc.sql("SELECT COUNT(*) FROM SPRING_SESSION").query(Integer.class).single();
    }

    @Test
    void postWithoutCsrfTokenIsRefused() throws Exception {
        mvc.perform(post("/api/actuator/health")).andExpect(status().isForbidden());
    }
}
