package com.datasoft.uir.report;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.report.ReportController.DeveloperReportRow;
import com.datasoft.uir.report.ReportController.ReportCard;
import com.datasoft.uir.report.ReportController.ReportPriority;
import com.datasoft.uir.report.ReportController.ReportSummary;
import com.datasoft.uir.report.ReportController.ReportValue;
import com.datasoft.uir.report.ReportController.ReportWeek;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.Side;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The numbers of UC25, with the meanings of section 12. A client gets the numbers of the own company, a PM those of the own teams. Datasoft never
 * gets a number from work inside the office of a client (4.4): not its time, its deadlines, its stars or how often it was opened again.
 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ReportService {

    private static final int LONGEST = 366;
    /** More colours cannot be told apart in a chart. */
    private static final int CLIENTS = 5;

    private final JdbcClient jdbc;
    private final SettingsService settings;
    private final DeadlineService deadlines;
    private final Backups backups;

    public ReportService(JdbcClient jdbc, SettingsService settings, DeadlineService deadlines, Backups backups) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.deadlines = deadlines;
        this.backups = backups;
    }

    /** Which tickets count, and from when until when. */
    private record Scope(String tickets, Map<String, Object> values, boolean ofClient) {

        /** Rows of another table that belong to the time at Datasoft. For the client, everything counts. */
        String sinceArrival(String time) {
            return ofClient ? "" : " AND " + time + " >= t.sent_to_datasoft_at AND t.route <> 'INTERNAL'";
        }
    }

    private Scope scope(CurrentUser me, LocalDate from, LocalDate to, Long clientId) {
        if (to.isBefore(from)) {
            throw new ApiException(ErrorCode.RULE_BROKEN, "The last day must not be before the first day.");
        }
        if (ChronoUnit.DAYS.between(from, to) > LONGEST) {
            throw new ApiException(ErrorCode.RULE_BROKEN, "Please choose at most one year.");
        }
        Map<String, Object> values = new HashMap<>();
        values.put("from", utc(from));
        values.put("to", utc(to.plusDays(1)));
        boolean ofClient = me.role().side() == Side.CLIENT;
        List<String> rules = new ArrayList<>();
        if (ofClient) {
            // Never from the request (4.2, rule 1).
            rules.add("t.client_id = :client");
            values.put("client", me.clientId());
        } else {
            rules.add("t.sent_to_datasoft_at IS NOT NULL");
            if (clientId != null) {
                rules.add("t.client_id = :client");
                values.put("client", clientId);
            }
            if (me.role() == Role.PROJECT_MANAGER) {
                // Also tickets that were handed over to this PM, while the team still has another one.
                rules.add("(t.pm_id IN (:pms) OR t.team_id IN (SELECT p.id FROM project_team p WHERE p.pm_id IN (:pms)))");
                values.put("pms", backups.actingIds(me.id()));
            } else if (me.role() != Role.DATASOFT_ADMIN && me.role() != Role.OVERALL_ADMIN) {
                // Someone else at Datasoft who was given the right to see reports.
                rules.add("t.client_id IN (SELECT a.client_id FROM client_analyzer a WHERE a.analyzer_id IN (:pms))");
                values.put("pms", backups.actingIds(me.id()));
            }
        }
        return new Scope(String.join(" AND ", rules), values, ofClient);
    }

    private LocalDateTime utc(LocalDate day) {
        return LocalDateTime.ofInstant(day.atStartOfDay(settings.zone()).toInstant(), ZoneOffset.UTC);
    }

    private JdbcClient.StatementSpec query(String sql, Scope scope) {
        return jdbc.sql(sql).params(scope.values());
    }

    public ReportSummary summary(CurrentUser me, LocalDate from, LocalDate to, Long clientId) {
        Scope scope = scope(me, from, to, clientId);
        return new ReportSummary(cards(scope), weeks(scope, from, to), inTime(scope), scope.ofClient() ? "Who solved our tickets" : "Tickets by client");
    }

    /** For the heading of a file. null for all companies, and for a company that this person has no ticket of. */
    public String clientName(CurrentUser me, LocalDate from, LocalDate to, Long clientId) {
        Scope scope = scope(me, from, to, clientId);
        if (!scope.values().containsKey("client")) {
            return null;
        }
        return query("SELECT c.name FROM client c WHERE c.id = :client AND EXISTS (SELECT 1 FROM ticket t WHERE " + scope.tickets() + ")", scope).query(String.class).optional().orElse(null);
    }

    // ---- the five numbers

    private List<ReportCard> cards(Scope scope) {
        long received = query("SELECT COUNT(*) FROM ticket t WHERE t.submitted_at >= :from AND t.submitted_at < :to AND " + scope.tickets(), scope).query(Long.class).single();
        long[] seconds = query("SELECT TIMESTAMPDIFF(SECOND, t.submitted_at, t.solved_at) FROM ticket t WHERE " + solved(scope), scope).query(Long.class).list().stream()
                .mapToLong(Long::longValue).sorted().toArray();
        long late = query("SELECT COUNT(DISTINCT t.id) FROM ticket_deadline d JOIN ticket t ON t.id = d.ticket_id WHERE d.state = 'MISSED' AND d.ended_at >= :from AND d.ended_at < :to AND "
                + scope.tickets() + scope.sinceArrival("d.started_at"), scope).query(Long.class).single();
        long reopened = query("SELECT COUNT(DISTINCT t.id) FROM ticket_event e JOIN ticket t ON t.id = e.ticket_id WHERE e.action = 'REOPEN' AND e.created_at >= :from AND e.created_at < :to AND "
                + scope.tickets() + (scope.ofClient() ? "" : " AND e.visibility = 'BOTH'"), scope).query(Long.class).single();
        record Stars(Double average, long number) {
        }
        Stars stars = query("SELECT AVG(r.stars) AS average, COUNT(*) AS number FROM ticket_rating r JOIN ticket t ON t.id = r.ticket_id WHERE r.rated_at >= :from AND r.rated_at < :to AND "
                + scope.tickets() + scope.sinceArrival("r.rated_at"), scope).query((row, line) -> new Stars(row.getObject("average") == null ? null : row.getDouble("average"), row.getLong("number"))).single();
        return List.of(new ReportCard("RECEIVED", "Tickets came in", String.valueOf(received), null),
                new ReportCard("TIME", "Average time to solve", seconds.length == 0 ? "No ticket yet" : time((long) Arrays.stream(seconds).average().orElseThrow()),
                        seconds.length == 0 ? null : "Middle value: " + time(median(seconds))),
                new ReportCard("LATE", "Late", String.valueOf(late), null), new ReportCard("REOPENED", "Opened again", String.valueOf(reopened), null),
                new ReportCard("STARS", scope.ofClient() ? "Stars we gave" : "Client stars", stars.average() == null ? "No stars yet" : String.format(Locale.ENGLISH, "%.1f of 5", stars.average()),
                        stars.number() == 0 ? null : "From " + stars.number() + (stars.number() == 1 ? " ticket" : " tickets")));
    }

    /** A ticket that was opened again has no solved_at until it is solved once more. */
    private static String solved(Scope scope) {
        return "t.solved_at >= :from AND t.solved_at < :to AND t.status IN ('SOLVED', 'CLOSED') AND " + scope.tickets() + (scope.ofClient() ? "" : " AND t.route <> 'INTERNAL'");
    }

    private static long median(long[] sorted) {
        int middle = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
    }

    /** Normal time, day and night: "45 min", "6 h 40 min" or "2 days 3 h". */
    static String time(long seconds) {
        long minutes = seconds / 60;
        long days = minutes / 1440;
        long hours = minutes % 1440 / 60;
        if (days > 0) {
            return days + (days == 1 ? " day" : " days") + (hours > 0 ? " " + hours + " h" : "");
        }
        return (hours > 0 ? hours + " h " : "") + minutes % 60 + " min";
    }

    // ---- the charts

    /** The week starts on Sunday, as in the office. For a client: who solved it. For Datasoft: which client it came from. */
    private List<ReportWeek> weeks(Scope scope, LocalDate from, LocalDate to) {
        record Line(LocalDate day, String label, long number) {
        }
        String day = "DATE(CONVERT_TZ(%s, '+00:00', '" + settings.zone().getRules().getOffset(from.atStartOfDay(settings.zone()).toInstant()) + "'))";
        List<Line> lines = (scope.ofClient()
                ? query("SELECT " + day.formatted("t.solved_at") + " AS day, IF(t.route = 'INTERNAL', 'Solved inside', 'Datasoft') AS label, COUNT(*) AS number FROM ticket t WHERE " + solved(scope)
                        + " GROUP BY day, label", scope)
                : query("SELECT " + day.formatted("t.submitted_at") + " AS day, c.name AS label, COUNT(*) AS number FROM ticket t JOIN client c ON c.id = t.client_id "
                        + "WHERE t.submitted_at >= :from AND t.submitted_at < :to AND " + scope.tickets() + " GROUP BY day, c.id, c.name", scope))
                .query((row, number) -> new Line(row.getObject("day", LocalDate.class), row.getString("label"), row.getLong("number"))).list();
        Map<String, Long> totals = new TreeMap<>();
        lines.forEach(line -> totals.merge(line.label(), line.number(), Long::sum));
        List<String> labels = scope.ofClient() ? List.of("Solved inside", "Datasoft")
                : totals.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).limit(CLIENTS).map(Map.Entry::getKey).toList();
        boolean others = !scope.ofClient() && totals.size() > CLIENTS;
        Map<LocalDate, Map<String, Long>> weeks = new LinkedHashMap<>();
        for (LocalDate week = sunday(from); !week.isAfter(to); week = week.plusWeeks(1)) {
            Map<String, Long> values = new LinkedHashMap<>();
            labels.forEach(label -> values.put(label, 0L));
            if (others) {
                values.put("Others", 0L);
            }
            weeks.put(week, values);
        }
        lines.forEach(line -> weeks.computeIfPresent(sunday(line.day()), (week, values) -> {
            values.merge(labels.contains(line.label()) ? line.label() : "Others", line.number(), Long::sum);
            return values;
        }));
        return weeks.entrySet().stream().map(week -> new ReportWeek(week.getKey(), week.getValue().entrySet().stream().map(value -> new ReportValue(value.getKey(), value.getValue())).toList())).toList();
    }

    private static LocalDate sunday(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
    }

    private List<ReportPriority> inTime(Scope scope) {
        Map<Priority, long[]> found = new HashMap<>();
        query("SELECT d.priority, SUM(d.state = 'MET'), COUNT(*) FROM ticket_deadline d JOIN ticket t ON t.id = d.ticket_id WHERE d.state IN ('MET', 'MISSED') AND d.ended_at >= :from "
                + "AND d.ended_at < :to AND " + scope.tickets() + scope.sinceArrival("d.started_at") + " GROUP BY d.priority", scope)
                .query(row -> {
                    found.put(Priority.valueOf(row.getString(1)), new long[] {row.getLong(2), row.getLong(3)});
                });
        return Arrays.stream(Priority.values()).map(priority -> {
            long[] numbers = found.getOrDefault(priority, new long[] {0, 0});
            String goal = deadlines.within(priority);
            return new ReportPriority(priority, numbers[1] == 0 ? null : (int) Math.round(100.0 * numbers[0] / numbers[1]), numbers[1], goal == null ? "A person sets the date" : goal);
        }).toList();
    }

    // ---- by developer

    /** Only for the PM of the team and the Overall Administrator, whatever the rights of the roles say (4.2, rule 3). */
    public List<DeveloperReportRow> developers(CurrentUser me, LocalDate from, LocalDate to, Long clientId) {
        if (me.role() != Role.PROJECT_MANAGER && me.role() != Role.OVERALL_ADMIN) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Only a Project Manager and the Overall Administrator see this report.");
        }
        Scope scope = scope(me, from, to, clientId);
        // Who finished the work before the ticket was solved. After "still not working", the work of the first time is over and does not count twice.
        String work = " FROM ticket_assignment a JOIN ticket t ON t.id = a.ticket_id JOIN app_user u ON u.id = a.developer_id WHERE a.work_status = 'DONE' AND " + scope.tickets();
        record Line(String name, long solved, Double average) {
        }
        Map<Long, Line> solved = new TreeMap<>();
        query("SELECT u.id, u.full_name, COUNT(DISTINCT t.id), AVG(TIMESTAMPDIFF(SECOND, a.assigned_at, t.solved_at)) / 3600" + work + " AND a.ended_at IS NULL AND " + solved(scope)
                + " GROUP BY u.id, u.full_name", scope).query(row -> {
                    solved.put(row.getLong(1), new Line(row.getString(2), row.getLong(3), row.getObject(4) == null ? null : row.getDouble(4)));
                });
        Map<Long, String> names = new TreeMap<>();
        solved.forEach((id, line) -> names.put(id, line.name()));
        Map<Long, Long> late = numbers("SELECT u.id, u.full_name, COUNT(DISTINCT t.id) FROM ticket_deadline d JOIN ticket t ON t.id = d.ticket_id JOIN ticket_assignment a ON a.ticket_id = t.id "
                + "JOIN app_user u ON u.id = a.developer_id WHERE d.state = 'MISSED' AND d.ended_at >= :from AND d.ended_at < :to AND a.assigned_at <= d.due_at AND (a.ended_at IS NULL OR a.ended_at > d.due_at) AND "
                + scope.tickets() + scope.sinceArrival("d.started_at") + " GROUP BY u.id, u.full_name", scope, names);
        Map<Long, Long> reopened = numbers("SELECT u.id, u.full_name, COUNT(DISTINCT t.id) FROM ticket_event e JOIN ticket t ON t.id = e.ticket_id JOIN ticket_assignment a ON a.ticket_id = t.id "
                + "JOIN app_user u ON u.id = a.developer_id WHERE e.action = 'REOPEN' AND e.visibility = 'BOTH' AND e.created_at >= :from AND e.created_at < :to AND a.work_status = 'DONE' AND a.assigned_at < e.created_at "
                // Work that was over before is not to blame.
                + "AND (a.ended_at IS NULL OR a.ended_at >= e.created_at) AND "
                + scope.tickets() + " GROUP BY u.id, u.full_name", scope, names);
        return names.entrySet().stream().sorted(Map.Entry.comparingByValue()).map(one -> {
            Line line = solved.getOrDefault(one.getKey(), new Line(one.getValue(), 0, null));
            return new DeveloperReportRow(one.getKey(), one.getValue(), line.solved(), late.getOrDefault(one.getKey(), 0L), reopened.getOrDefault(one.getKey(), 0L),
                    line.average() == null ? null : time((long) (line.average() * 3600)));
        }).toList();
    }

    private Map<Long, Long> numbers(String sql, Scope scope, Map<Long, String> names) {
        Map<Long, Long> found = new HashMap<>();
        query(sql, scope).query(row -> {
            found.put(row.getLong(1), row.getLong(3));
            names.put(row.getLong(1), row.getString(2));
        });
        return found;
    }
}
