package com.datasoft.uir.ticket.action;

import static com.datasoft.uir.ticket.action.ActionRunner.broken;

import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.ticket.action.ActionRunner.Ask;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketAssignment;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The PM plans the work (UC14). The other actions of the PM come in phase 6. */
@Service
@Transactional
public class PlanService {

    private final ActionRunner runner;
    private final AppUserRepository users;
    private final DeadlineService deadlines;
    private final JdbcClient jdbc;
    private final EntityManager em;

    public PlanService(ActionRunner runner, AppUserRepository users, DeadlineService deadlines, JdbcClient jdbc, EntityManager em) {
        this.runner = runner;
        this.users = users;
        this.deadlines = deadlines;
        this.jdbc = jdbc;
        this.em = em;
    }

    public void plan(Ask ask, Priority priority, Instant dueAt, List<Long> developerIds, String note) {
        runner.act(ask, TicketAction.PLAN, step -> {
            Ticket ticket = step.ticket;
            List<AppUser> developers = new TreeSet<>(developerIds).stream().map(id -> developer(ticket, id)).toList();
            for (AppUser developer : developers) {
                TicketAssignment work = new TicketAssignment();
                work.setTicket(ticket);
                work.setDeveloper(developer);
                work.setAssignedBy(step.actor);
                work.setAssignedAt(step.now);
                em.persist(work);
            }
            step.moveTo(TicketStatus.PLANNED);
            deadlines.start(ticket, priority, dueAt, step.actor, step.now, null);
            step.note(Visibility.PM_TEAM, note);
            String names = developers.stream().map(AppUser::getFullName).collect(Collectors.joining(" and "));
            step.history(Visibility.BOTH, new Texts("Planned the work and set the deadline", null, "Gave the work to the development team", "Gave the work to " + names));
            developers.forEach(developer -> step.needs(developer, Step.firstName(step.actor) + " gave you " + ticket.getTicketNo(), priority == Priority.CRITICAL));
            step.inform(ticket.getAnalyzer(), "Planned: " + ticket.getTicketNo());
            step.inform(ticket.getSupervisor(), "Planned: " + ticket.getTicketNo());
        });
    }

    /** Only active developers of the team of this ticket. */
    private AppUser developer(Ticket ticket, long id) {
        boolean inTeam = ticket.getTeam() != null && jdbc.sql("SELECT COUNT(*) FROM team_member WHERE team_id = ? AND developer_id = ?")
                .params(ticket.getTeam().getId(), id).query(Integer.class).single() == 1;
        return users.hold(id).filter(user -> inTeam && user.getRole() == Role.DEVELOPER && user.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> broken("Please choose only active developers of this team."));
    }
}
