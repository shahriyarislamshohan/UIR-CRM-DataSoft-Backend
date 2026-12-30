package com.datasoft.uir.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.datasoft.uir.TestDatabase;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** With a real server, because only Tomcat opens the error page. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestDatabase.class)
class SessionNotReadableTest {

    @MockitoBean
    JdbcIndexedSessionRepository sessions;

    @LocalServerPort
    int port;

    @Test
    void theUserSeesAnErrorAndNotTheLoginPage() throws Exception {
        when(sessions.findById(anyString())).thenThrow(new DataAccessResourceFailureException("SELECT secret"));
        String cookie = "UIR_SESSION=" + Base64.getEncoder().encodeToString("some-session".getBytes());

        HttpResponse<String> answer = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/tickets")).header("Cookie", cookie).build(),
                HttpResponse.BodyHandlers.ofString());

        verify(sessions, atLeastOnce()).findById(anyString());
        assertThat(answer.statusCode()).isEqualTo(500);
        assertThat(answer.body()).contains("\"code\":\"SERVER_ERROR\"", "\"type\":\"about:blank\"").doesNotContain("SELECT", "Exception");
    }
}
