package com.datasoft.uir.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.datasoft.uir.TestDatabase;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** The limits count the address that Express sends. With a real server, because Tomcat reads the header. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestDatabase.class)
class RealAddressTest {

    @LocalServerPort
    int port;

    private int ask(String address) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/tokens/none"))
                .header("X-Forwarded-For", address).build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void eachUserBehindExpressHasAnOwnLimit() throws Exception {
        for (int i = 0; i < TryLimiter.PER_IP; i++) {
            assertThat(ask("203.0.113.7")).isEqualTo(200);
        }
        assertThat(ask("203.0.113.7")).isEqualTo(429);
        assertThat(ask("203.0.113.8")).isEqualTo(200);
    }
}
