package com.datasoft.uir;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicBoolean;
import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Cleans uir_test once for each test run and runs all scripts again. Stops at any other database. */
@TestConfiguration(proxyBeanMethods = false)
public class TestDatabase {

    static final String ONLY_ALLOWED = "uir_test";
    private static final AtomicBoolean CLEANED = new AtomicBoolean();

    @Bean
    FlywayMigrationStrategy cleanThenMigrate() {
        return flyway -> {
            if (!CLEANED.get()) {
                clean(flyway);
                CLEANED.set(true);
            }
            flyway.migrate();
        };
    }

    /** Asks the server for the name, so a wrong address or setting cannot trick the check. */
    static void clean(Flyway flyway) {
        String name;
        try (Connection connection = flyway.getConfiguration().getDataSource().getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("SELECT DATABASE()")) {
            result.next();
            name = result.getString(1);
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot read the database name, so nothing is cleaned", e);
        }
        if (!ONLY_ALLOWED.equals(name)) {
            throw new IllegalStateException("Tests may only clean " + ONLY_ALLOWED + ", not " + name);
        }
        flyway.clean();
    }
}
