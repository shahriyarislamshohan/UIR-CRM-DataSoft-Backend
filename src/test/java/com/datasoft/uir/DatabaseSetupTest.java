package com.datasoft.uir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class DatabaseSetupTest extends IntegrationTest {

    @Autowired
    JdbcClient jdbc;

    @Autowired
    Flyway flyway;

    @Test
    void serverIsNewEnough() {
        // VERSION() says only 8.4.13 for 8.4.13.1. This one has the full number.
        String version = jdbc.sql("SELECT @@version_with_update").query(String.class).single();
        int[] actual = Arrays.stream(version.split("\\.")).mapToInt(Integer::parseInt).toArray();

        assertThat(version).startsWith("8.4.");
        assertThat(Arrays.compare(actual, new int[] {8, 4, 13, 1})).as(version).isNotNegative();
    }

    @Test
    void scriptsV1ToV5AreInTheTestDatabase() {
        assertThat(jdbc.sql("SELECT DATABASE()").query(String.class).single()).isEqualTo("uir_test");
        assertThat(Arrays.stream(flyway.info().applied()).map(script -> script.getVersion().getVersion()))
                .startsWith("1", "2", "3", "4", "5");
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void theApplicationIsTheLimitedUser() {
        assertThat(jdbc.sql("SELECT CURRENT_USER()").query(String.class).single()).isEqualTo("uir_app@localhost");
    }

    @Test
    void theApplicationCannotEmptyTheHistory() {
        assertThatThrownBy(() -> jdbc.sql("TRUNCATE TABLE ticket_event").update())
                .rootCause()
                .hasMessageContaining("DROP command denied to user 'uir_app'@'localhost'");
    }
}
