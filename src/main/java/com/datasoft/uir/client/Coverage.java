package com.datasoft.uir.client;

import com.datasoft.uir.user.AppUser;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Which team and which people at Datasoft are for a product of a client (5.4 and UC12). */
@Component
public class Coverage {

    public record TeamOfClient(long teamId, String teamName, long pmId, String pmName, boolean coversProduct) {
    }

    private final JdbcClient jdbc;
    private final ClientAnalyzerRepository analyzers;

    public Coverage(JdbcClient jdbc, ClientAnalyzerRepository analyzers) {
        this.jdbc = jdbc;
        this.analyzers = analyzers;
    }

    /** Active teams of the client with an active PM. The team of the product comes first. */
    public List<TeamOfClient> teams(long clientId, long clientProductId) {
        return jdbc.sql("""
                SELECT t.id AS team_id, t.name AS team_name, u.id AS pm_id, u.full_name AS pm_name,
                       EXISTS (SELECT 1 FROM team_product x WHERE x.team_id = t.id AND x.client_product_id = :product) AS covers_product
                FROM project_team t JOIN app_user u ON u.id = t.pm_id
                WHERE t.client_id = :client AND t.active AND u.status = 'ACTIVE' ORDER BY covers_product DESC, t.name""")
                .param("client", clientId).param("product", clientProductId).query(TeamOfClient.class).list();
    }

    public Optional<TeamOfClient> suggested(long clientId, long clientProductId) {
        return teams(clientId, clientProductId).stream().filter(TeamOfClient::coversProduct).findFirst();
    }

    /** Active Analyzers of the client, the main one first. */
    public List<AppUser> analyzers(long clientId) {
        return analyzers.active(clientId);
    }

    public Optional<AppUser> mainAnalyzer(long clientId) {
        return analyzers.ofClient(clientId, true).stream().findFirst();
    }

    /** Texts such as "an Analyzer". Empty means that this product can be sent. */
    public List<String> missing(long clientId, long clientProductId) {
        List<String> missing = new ArrayList<>();
        if (mainAnalyzer(clientId).isEmpty()) {
            missing.add("an Analyzer");
        }
        if (suggested(clientId, clientProductId).isEmpty()) {
            missing.add("a team with a PM for this product");
        }
        return missing;
    }
}
