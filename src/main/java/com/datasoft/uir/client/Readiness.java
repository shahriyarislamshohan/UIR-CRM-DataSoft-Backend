package com.datasoft.uir.client;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** What a client still needs before it can send tickets to Datasoft (UC3 and 5.3). */
@Component
public class Readiness {

    private final JdbcClient jdbc;

    public Readiness(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One supported product. pm is null without a PM who can still log in. team is null without an active team. */
    private record Covered(long clientId, String product, String team, String pm) {
    }

    /** Texts such as "an Analyzer" and "a PM". An empty list means ready. */
    public Map<Long, List<String>> missing(Collection<Long> clientIds) {
        if (clientIds.isEmpty()) {
            return Map.of();
        }
        List<Long> withAnalyzer = jdbc.sql("""
                SELECT a.client_id FROM client_analyzer a JOIN app_user u ON u.id = a.analyzer_id
                WHERE a.is_primary AND u.status <> 'DEACTIVATED' AND a.client_id IN (:ids)""")
                .param("ids", clientIds).query(Long.class).list();
        Map<Long, List<Covered>> products = jdbc.sql("""
                SELECT p.client_id, p.name AS product, t.name AS team, u.full_name AS pm
                FROM client_product p
                LEFT JOIN team_product x ON x.client_product_id = p.id
                LEFT JOIN project_team t ON t.id = x.team_id AND t.active
                LEFT JOIN app_user u ON u.id = t.pm_id AND u.status <> 'DEACTIVATED'
                WHERE p.product_id IS NOT NULL AND p.active AND p.client_id IN (:ids) ORDER BY p.name""")
                .param("ids", clientIds).query(Covered.class).list().stream().collect(Collectors.groupingBy(Covered::clientId));
        return clientIds.stream().distinct().collect(Collectors.toMap(Function.identity(),
                id -> texts(withAnalyzer.contains(id), products.getOrDefault(id, List.of()))));
    }

    private static List<String> texts(boolean analyzer, List<Covered> products) {
        List<String> missing = new ArrayList<>();
        if (!analyzer) {
            missing.add("an Analyzer");
        }
        if (products.isEmpty()) {
            missing.add("a product that Datasoft supports");
            return missing;
        }
        List<String> noTeam = products.stream().filter(row -> row.team() == null).map(Covered::product).toList();
        if (noTeam.size() == products.size()) {
            missing.add("a team");
        } else if (!noTeam.isEmpty()) {
            missing.add("a team for " + String.join(", ", noTeam));
        }
        List<String> noPm = products.stream().filter(row -> row.team() != null && row.pm() == null).map(Covered::team).distinct().toList();
        if (noTeam.size() == products.size() || noPm.size() == products.stream().map(Covered::team).distinct().count()) {
            missing.add("a PM");
        } else {
            noPm.forEach(team -> missing.add("a PM for " + team));
        }
        return missing;
    }
}
