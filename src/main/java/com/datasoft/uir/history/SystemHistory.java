package com.datasoft.uir.history;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.history.SystemHistoryController.HistoryKind;
import com.datasoft.uir.history.SystemHistoryController.SystemHistoryLine;
import com.datasoft.uir.user.Role;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Every step in the whole system, the newest first: changes by administrators and the steps of all tickets (UC26). */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class SystemHistory {

    /** Older lines are found with a date, so nobody scrolls through thousands of pages. */
    private static final int DEEPEST = 10_000;

    private final JdbcClient jdbc;
    private final SettingsService settings;
    private final JsonMapper json;

    public SystemHistory(JdbcClient jdbc, SettingsService settings, JsonMapper json) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.json = json;
    }

    private record Line(boolean ofTicket, Instant at, String actor, String action, String type, String id, Map<String, Object> detail, String text) {
    }

    /** It has names of developers and inside steps of every client. So the role counts here, also when someone gives the right to another role. */
    PageResponse<SystemHistoryLine> page(CurrentUser me, HistoryKind kind, LocalDate from, LocalDate to, PageQuery paging) {
        if (me.role() != Role.OVERALL_ADMIN) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Only the Overall Administrator sees the history of the whole system.");
        }
        int end = (paging.page() + 1) * paging.size();
        if (end > DEEPEST) {
            throw new ApiException(ErrorCode.RULE_BROKEN, "Please choose a date to see older lines.");
        }
        Map<String, Object> values = new HashMap<>(Map.of("most", end, "first", paging.page() * paging.size(), "size", paging.size()));
        String period = period(from, to, values);
        List<String> parts = new ArrayList<>();
        List<String> counts = new ArrayList<>();
        if (kind == null || kind != HistoryKind.TICKET) {
            String where = period + (kind == null ? "" : " AND h.entity_type IN (:types)" + (kind == HistoryKind.LOGIN ? " AND h.action IN (:logins)" : kind == HistoryKind.USER ? " AND h.action NOT IN (:logins)" : ""));
            if (kind != null) {
                values.put("types", kind.types());
                values.put("logins", HistoryTexts.LOGINS);
            }
            parts.add("(SELECT 0 AS of_ticket, h.id, h.created_at, h.actor_id, h.action, h.entity_type, h.entity_id, h.detail, NULL AS text FROM audit_log h WHERE TRUE" + where
                    + " ORDER BY h.id DESC LIMIT :most)");
            counts.add("(SELECT COUNT(*) FROM audit_log h WHERE TRUE" + where + ")");
        }
        if (kind == null || kind == HistoryKind.TICKET) {
            parts.add("(SELECT 1 AS of_ticket, h.id, h.created_at, h.actor_id, h.action, 'ticket' AS entity_type, CAST(h.ticket_id AS CHAR) AS entity_id, h.private_detail AS detail, h.public_message AS text FROM ticket_event h WHERE TRUE" + period
                    + " ORDER BY h.id DESC LIMIT :most)");
            counts.add("(SELECT COUNT(*) FROM ticket_event h WHERE TRUE" + period + ")");
        }
        List<Line> lines = jdbc.sql("SELECT x.*, u.full_name FROM (" + String.join(" UNION ALL ", parts) + ") x LEFT JOIN app_user u ON u.id = x.actor_id "
                + "ORDER BY x.created_at DESC, x.of_ticket, x.id DESC LIMIT :size OFFSET :first").params(values)
                .query((row, number) -> new Line(row.getBoolean("of_ticket"), row.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC), row.getString("full_name"),
                        row.getString("action"), row.getString("entity_type"), row.getString("entity_id"), detail(row.getString("detail")), row.getString("text"))).list();
        long total = jdbc.sql("SELECT " + String.join(" + ", counts)).params(values).query(Long.class).single();
        Map<String, String> names = names(lines);
        return new PageResponse<>(lines.stream().map(line -> view(line, names)).toList(), paging.page(), paging.size(), Math.min(total, DEEPEST));
    }

    private String period(LocalDate from, LocalDate to, Map<String, Object> values) {
        String rules = "";
        if (from != null) {
            rules += " AND h.created_at >= :from";
            values.put("from", LocalDateTime.ofInstant(from.atStartOfDay(settings.zone()).toInstant(), ZoneOffset.UTC));
        }
        if (to != null) {
            rules += " AND h.created_at < :to";
            values.put("to", LocalDateTime.ofInstant(to.plusDays(1).atStartOfDay(settings.zone()).toInstant(), ZoneOffset.UTC));
        }
        return rules;
    }

    private Map<String, Object> detail(String text) {
        return text == null ? Map.of() : json.readValue(text, new TypeReference<Map<String, Object>>() {
        });
    }

    /** The names behind the numbers, with one query for each kind. */
    private Map<String, String> names(List<Line> lines) {
        Map<String, String> found = new HashMap<>();
        Map<String, String> tables = Map.of("ticket", "SELECT id, ticket_no FROM ticket", "app_user", "SELECT id, full_name FROM app_user", "client", "SELECT id, name FROM client",
                "project_team", "SELECT id, name FROM project_team");
        lines.stream().filter(line -> tables.containsKey(line.type()) && line.id() != null).collect(Collectors.groupingBy(Line::type, Collectors.mapping(Line::id, Collectors.toSet())))
                .forEach((type, ids) -> jdbc.sql(tables.get(type) + " WHERE id IN (:ids)").param("ids", ids.stream().map(Long::valueOf).toList())
                        .query(row -> {
                            found.put(type + " " + row.getLong(1), row.getString(2));
                        }));
        return found;
    }

    private static SystemHistoryLine view(Line line, Map<String, String> names) {
        String name = names.get(line.type() + " " + line.id());
        HistoryKind kind = line.ofTicket() ? HistoryKind.TICKET : HistoryKind.of(line.type(), line.action());
        String text = line.ofTicket() ? HistoryTexts.ofTicket(line.text(), line.detail()) : HistoryTexts.ofChange(line.action(), name, line.detail());
        return new SystemHistoryLine(line.at(), line.actor() == null ? "UIR" : line.actor(), text, kind, line.ofTicket() ? name : null);
    }
}
