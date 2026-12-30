package com.datasoft.uir.team;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.team.TeamController.DeveloperWorkload;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.Role;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** How much open work each developer has (UC14). It has names of developers, so only the PM of the team and the Overall Administrator get it. */
@Service
@Transactional(readOnly = true)
public class Workload {

    /** Finished work and tickets that wait for the client to check do not keep anyone busy. */
    private static final String QUERY = """
            SELECT u.id, u.full_name,
                   (SELECT COUNT(*) FROM ticket_assignment a JOIN ticket t ON t.id = a.ticket_id
                    WHERE a.developer_id = u.id AND a.ended_at IS NULL AND a.work_status <> 'DONE' AND t.status NOT IN ('SOLVED', 'CLOSED')) AS open_tickets,
                   (SELECT COUNT(*) FROM ticket_assignment a JOIN ticket t ON t.id = a.ticket_id JOIN ticket_deadline d ON d.ticket_id = t.id AND d.state = 'ACTIVE'
                    WHERE a.developer_id = u.id AND a.ended_at IS NULL AND a.work_status <> 'DONE' AND d.due_at < COALESCE(d.paused_at, :now)) AS late,
                   EXISTS (SELECT 1 FROM user_leave l WHERE l.user_id = u.id AND :today BETWEEN l.start_date AND l.end_date) AS on_leave
            FROM app_user u WHERE u.status = 'ACTIVE' AND u.role = 'DEVELOPER' AND (u.id IN (SELECT m.developer_id FROM team_member m WHERE m.team_id = :team)
                  OR u.id IN (SELECT w.developer_id FROM ticket_assignment w WHERE w.ticket_id = :ticket AND w.ended_at IS NULL))
            ORDER BY u.full_name, u.id""";

    private final JdbcClient jdbc;
    private final Backups backups;
    private final Clock clock;

    public Workload(JdbcClient jdbc, Backups backups, Clock clock) {
        this.jdbc = jdbc;
        this.backups = backups;
        this.clock = clock;
    }

    /** 404 for the team of someone else, so nobody learns that it exists. */
    List<DeveloperWorkload> ofTeam(CurrentUser me, long teamId) {
        Long pm = jdbc.sql("SELECT pm_id FROM project_team WHERE id = ?").param(teamId).query(Long.class).optional().orElse(null);
        boolean leads = me.role() == Role.PROJECT_MANAGER && pm != null && backups.actingIds(me.id()).contains(pm);
        boolean exists = jdbc.sql("SELECT COUNT(*) FROM project_team WHERE id = ?").param(teamId).query(Integer.class).single() == 1;
        if (!exists || !(leads || me.role() == Role.OVERALL_ADMIN)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "Team not found.");
        }
        return read(teamId, 0);
    }

    /** The developers to choose from: the team, and those who work on this ticket already. The caller checks who may read it. */
    public List<DeveloperWorkload> forTicket(Long teamId, long ticketId) {
        return read(teamId == null ? 0 : teamId, ticketId);
    }

    private List<DeveloperWorkload> read(long teamId, long ticketId) {
        return jdbc.sql(QUERY).param("team", teamId).param("ticket", ticketId).param("now", LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC))
                .param("today", backups.today()).query((row, number) -> new DeveloperWorkload(row.getLong("id"), row.getString("full_name"),
                        row.getInt("open_tickets"), row.getInt("late"), row.getBoolean("on_leave"))).list();
    }
}
