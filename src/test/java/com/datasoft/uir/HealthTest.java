package com.datasoft.uir;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class HealthTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void healthIsPublicAndShowsNoDetails() throws Exception {
        mvc.perform(get("/api/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"UP\"}"))
                .andExpect(result -> org.assertj.core.api.Assertions
                        .assertThat(result.getResponse().getContentAsString()).doesNotContain("MySQL", "components"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/actuator", "/api/actuator/env", "/actuator/health", "/api/v1/unknown", "/login", "/"})
    void everythingElseIsClosed(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().is4xxClientError());
    }

    @Test
    void postWithoutCsrfTokenIsRefused() throws Exception {
        mvc.perform(post("/api/actuator/health")).andExpect(status().isForbidden());
    }
}
