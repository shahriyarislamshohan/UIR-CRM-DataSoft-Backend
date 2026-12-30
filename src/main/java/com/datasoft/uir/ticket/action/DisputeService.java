package com.datasoft.uir.ticket.action;

import static com.datasoft.uir.ticket.action.ActionRunner.broken;

import com.datasoft.uir.client.Coverage;
import com.datasoft.uir.client.Coverage.TeamOfClient;
import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.dispute.DisputeStage;
import com.datasoft.uir.dispute.ProblemOwner;
import com.datasoft.uir.dispute.TicketDispute;
import com.datasoft.uir.dispute.TicketDisputeRepository;
import com.datasoft.uir.team.ProjectTeam;
import com.datasoft.uir.ticket.action.ActionRunner.Ask;
import com.datasoft.uir.ticket.domain.InfoRequestKind;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketAssignmentRepository;
import com.datasoft.uir.ticket.domain.TicketInfoRequestRepository;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What happens after the client disagrees (5.5): the PM gives an opinion, the Analyzer checks again, both administrators decide. */
@Service
@Transactional
public class DisputeService {

    private final ActionRunner runner;
    private final TicketDisputeRepository disputes;
    private final TicketAssignmentRepository assignments;
    private final TicketInfoRequestRepository questions;
    private final Coverage coverage;
    private final AppUserRepository users;
    private final DeadlineService deadlines;
    private final EntityManager em;

    public DisputeService(ActionRunner runner, TicketDisputeRepository disputes, TicketAssignmentRepository assignments,
            TicketInfoRequestRepository questions, Coverage coverage, AppUserRepository users, DeadlineService deadlines, EntityManager em) {
        this.runner = runner;
        this.disputes = disputes;
        this.assignments = assignments;
        this.questions = questions;
        this.coverage = coverage;
        this.users = users;
        this.deadlines = deadlines;
        this.em = em;
    }

    private TicketDispute dispute(Step step) {
        return disputes.ofTicket(step.ticket.getId()).orElseThrow();
    }

    public void askPm(Ask ask, long pmId) {
        runner.act(ask, TicketAction.DISPUTE_ASK_PM, step -> {
            AppUser pm = users.hold(pmId).filter(user -> user.getRole() == Role.PROJECT_MANAGER && user.getStatus() == UserStatus.ACTIVE)
                    .orElseThrow(() -> broken("Please choose an active Project Manager."));
            TicketDispute dispute = dispute(step);
            dispute.setRecheckPm(pm);
            dispute.setPmAskedAt(step.now);
            step.history(Visibility.DATASOFT, new Texts("Asked for an opinion", null, "Asked " + pm.getFullName() + " for an opinion", null));
            step.needs(pm, Step.firstName(step.actor) + " asks for your opinion: " + step.ticket.getTicketNo());
        });
    }

    public void pmOpinion(Ask ask, ProblemOwner owner, String text) {
        runner.act(ask, TicketAction.DISPUTE_PM_OPINION, step -> {
            TicketDispute dispute = dispute(step);
            dispute.setPmOpinionOwner(owner);
            dispute.setPmOpinion(text.strip());
            dispute.setPmOpinionAt(step.now);
            String opinion = owner == ProblemOwner.DATASOFT ? "it is ours. " : "it is not ours. ";
            step.history(Visibility.DATASOFT, new Texts("Gave an opinion", null, "Gave an opinion: " + opinion + text.strip(), null));
            step.needs(step.ticket.getAnalyzer(), Step.firstName(step.actor) + " answered: " + step.ticket.getTicketNo());
        });
    }

    public void recheck(Ask ask, ProblemOwner owner, String note) {
        runner.act(ask, TicketAction.DISPUTE_RECHECK, step -> {
            Ticket ticket = step.ticket;
            TicketDispute dispute = dispute(step);
            dispute.setRecheckNote(note.strip());
            dispute.setRecheckedAt(step.now);
            if (owner == ProblemOwner.DATASOFT) {
                resolve(dispute, ProblemOwner.DATASOFT, note.strip(), step.actor, step.now);
                if (!dispute.isContinueWork() || ticket.getPm() == null) {
                    giveTo(dispute.getRecheckPm(), ticket);
                    step.waitsAgain();
                }
                step.history(Visibility.BOTH, new Texts("Checked again. It is from the side of Datasoft", null, "Checked again. It is from our side: " + note.strip(), null));
                step.needs(ticket.getPm(), "It is ours: " + ticket.getTicketNo());
                step.inform(ticket.getSupervisor(), "Datasoft accepted " + ticket.getTicketNo());
                return;
            }
            dispute.setStage(DisputeStage.ADMIN_DECISION);
            if (!dispute.isContinueWork()) {
                step.moveTo(TicketStatus.RETURNED);
                ticket.setRoute(TicketRoute.INTERNAL);
                IntakeService.clearDatasoftPeople(ticket);
            }
            String text = "Checked again with the PM. Both sides still do not agree";
            step.history(Visibility.BOTH, new Texts(text, null, text + ": " + note.strip(), null));
            for (AppUser admin : administrators(ticket)) {
                step.needs(admin, "A final decision is needed: " + ticket.getTicketNo(), true);
            }
            step.inform(ticket.getSupervisor(), "Both administrators decide: " + ticket.getTicketNo());
        });
    }

    /** Of both sides. */
    private List<AppUser> administrators(Ticket ticket) {
        List<AppUser> all = new ArrayList<>(users.others(0, Role.CLIENT_ADMIN, ticket.getClient().getId(), UserStatus.ACTIVE));
        all.addAll(users.others(0, Role.DATASOFT_ADMIN, null, UserStatus.ACTIVE));
        return all;
    }

    private static void resolve(TicketDispute dispute, ProblemOwner owner, String note, AppUser by, Instant now) {
        dispute.setStage(DisputeStage.RESOLVED);
        dispute.setFinalOwner(owner);
        dispute.setFinalNote(note);
        dispute.setResolvedBy(by);
        dispute.setResolvedAt(now);
    }

    /** With the team that this PM leads for the client, or else the team of the product. */
    private void giveTo(AppUser pm, Ticket ticket) {
        List<TeamOfClient> teams = coverage.teams(ticket.getClient().getId(), ticket.getClientProduct().getId());
        TeamOfClient team = teams.stream().filter(row -> row.pmId() == pm.getId()).findFirst()
                .or(() -> teams.stream().filter(TeamOfClient::coversProduct).findFirst()).orElse(null);
        ticket.setPm(pm);
        ticket.setTeam(team == null ? null : em.getReference(ProjectTeam.class, team.teamId()));
    }

    public void propose(Ask ask, ProblemOwner owner, String note) {
        runner.act(ask, TicketAction.DISPUTE_PROPOSE, step -> {
            Ticket ticket = step.ticket;
            TicketDispute dispute = dispute(step);
            dispute.setProposedOwner(owner);
            dispute.setProposedNote(note.strip());
            dispute.setProposedBy(step.actor);
            dispute.setProposedAt(step.now);
            step.history(Visibility.BOTH, new Texts("Proposed a decision", "Proposed: " + solves(owner, ticket) + ". " + note.strip(),
                    "Proposed: " + solves(owner, ticket) + ". " + note.strip(), null));
            for (AppUser admin : administrators(ticket)) {
                boolean otherSide = (admin.getClient() == null) != (step.actor.getClient() == null);
                if (otherSide || step.reader.isOverallAdmin()) {
                    step.needs(admin, "Please agree or answer: " + ticket.getTicketNo(), true);
                }
            }
        });
    }

    private static String solves(ProblemOwner owner, Ticket ticket) {
        return (owner == ProblemOwner.DATASOFT ? "Datasoft" : ticket.getClient().getName()) + " solves it";
    }

    public void confirm(Ask ask) {
        runner.act(ask, TicketAction.DISPUTE_CONFIRM, step -> {
            Ticket ticket = step.ticket;
            TicketDispute dispute = dispute(step);
            ProblemOwner owner = dispute.getProposedOwner();
            resolve(dispute, owner, dispute.getProposedNote(), step.actor, step.now);
            AppUser analyzer = ticket.getAnalyzer();
            if (owner == ProblemOwner.DATASOFT) {
                if (ticket.getStatus() == TicketStatus.RETURNED) {
                    step.moveTo(TicketStatus.WITH_DATASOFT);
                    ticket.setRoute(TicketRoute.DATASOFT_DEV);
                    giveTo(dispute.getRecheckPm(), ticket);
                }
            } else if (ticket.getStatus() != TicketStatus.SOLVED && ticket.getStatus() != TicketStatus.CLOSED) {
                backToTheClient(step);
            }
            step.history(Visibility.BOTH, new Texts("Both administrators decided: " + solves(owner, ticket),
                    "Final decision of both administrators: " + solves(owner, ticket) + ". " + dispute.getFinalNote(),
                    "Final decision of both administrators: " + solves(owner, ticket) + ". " + dispute.getFinalNote(), null));
            step.needs(owner == ProblemOwner.DATASOFT ? ticket.getPm() : ticket.getSupervisor(), "Final decision: " + ticket.getTicketNo());
            step.inform(owner == ProblemOwner.DATASOFT ? ticket.getSupervisor() : analyzer, "Final decision: " + ticket.getTicketNo());
        });
    }

    /** The work at Datasoft stops, wherever it is. */
    private void backToTheClient(Step step) {
        Ticket ticket = step.ticket;
        step.inform(ticket.getPm(), "The client solves it: " + ticket.getTicketNo());
        assignments.active(ticket.getId()).forEach(work -> {
            work.setEndedAt(step.now);
            step.inform(work.getDeveloper(), "You do not have to work on this any more: " + ticket.getTicketNo());
        });
        questions.open(ticket.getId(), InfoRequestKind.CLIENT).ifPresent(row -> row.setAnsweredAt(step.now));
        deadlines.cancel(ticket, step.now);
        IntakeService.clearDatasoftPeople(ticket);
        ticket.setStatusBeforeWait(null);
        ticket.setHoldReasonCode(null);
        ticket.setRoute(TicketRoute.INTERNAL);
        step.moveTo(TicketStatus.IN_REVIEW);
    }
}
