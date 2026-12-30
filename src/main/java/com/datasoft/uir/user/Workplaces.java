package com.datasoft.uir.user;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** For which client companies a Datasoft person works: as developer, PM or Analyzer. */
@Component
public class Workplaces {

    private static final String LINKS = """
            SELECT m.developer_id AS user_id, t.client_id FROM team_member m JOIN project_team t ON t.id = m.team_id WHERE t.active
            UNION SELECT pm_id, client_id FROM project_team WHERE active AND pm_id IS NOT NULL
            UNION SELECT analyzer_id, client_id FROM client_analyzer""";

    private final JdbcClient jdbc;

    public Workplaces(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Map<Long, List<String>> companiesOf(Collection<Long> userIds) {
        Map<Long, List<String>> names = new HashMap<>();
        if (!userIds.isEmpty()) {
            jdbc.sql("SELECT l.user_id, c.name FROM (" + LINKS + ") l JOIN client c ON c.id = l.client_id WHERE l.user_id IN (:ids) ORDER BY c.name")
                    .param("ids", userIds)
                    .query(row -> {
                        names.computeIfAbsent(row.getLong("user_id"), id -> new ArrayList<>()).add(row.getString("name"));
                    });
        }
        return names;
    }

    Map<Long, Integer> teamsLedBy(Collection<Long> userIds) {
        Map<Long, Integer> numbers = new HashMap<>();
        if (!userIds.isEmpty()) {
            jdbc.sql("SELECT pm_id, COUNT(*) FROM project_team WHERE active AND pm_id IN (:ids) GROUP BY pm_id").param("ids", userIds)
                    .query(row -> {
                        numbers.put(row.getLong(1), row.getInt(2));
                    });
        }
        return numbers;
    }

    boolean isLinked(long userId) {
        return jdbc.sql("SELECT COUNT(*) FROM (" + LINKS + ") l WHERE l.user_id = ?").param(userId).query(Integer.class).single() > 0;
    }
}
