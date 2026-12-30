package com.datasoft.uir;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Uses a pretend server on purpose: if the check ever breaks, this test must not wipe a real database. */
class TestDatabaseTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"uir", "UIR_TEST", "uir_test2", "my_uir_test", "mysql", ""})
    void refusesToCleanAnyOtherDatabase(String name) throws SQLException {
        Flyway flyway = flywayConnectedTo(name);

        assertThatThrownBy(() -> TestDatabase.clean(flyway))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("only clean uir_test");
        verify(flyway, never()).clean();
    }

    @Test
    void cleansTheTestDatabase() throws SQLException {
        Flyway flyway = flywayConnectedTo("uir_test");

        TestDatabase.clean(flyway);

        verify(flyway).clean();
    }

    private static Flyway flywayConnectedTo(String name) throws SQLException {
        Flyway flyway = mock(Flyway.class, RETURNS_DEEP_STUBS);
        when(flyway.getConfiguration().getDataSource().getConnection().createStatement()
                .executeQuery(anyString()).getString(1)).thenReturn(name);
        return flyway;
    }
}
