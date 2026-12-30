package com.datasoft.uir.ticket.action;

import static com.datasoft.uir.ticket.action.ActionRunner.broken;

import com.datasoft.uir.client.ClientProduct;
import com.datasoft.uir.client.ClientProductRepository;
import com.datasoft.uir.client.Coverage;
import com.datasoft.uir.client.Coverage.TeamOfClient;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.dispute.DisputeStage;
import com.datasoft.uir.dispute.ProblemOwner;
import com.datasoft.uir.dispute.TicketDispute;
import com.datasoft.uir.dispute.TicketDisputeRepository;
import com.datasoft.uir.file.Attachment;
import com.datasoft.uir.file.FileService;
import com.datasoft.uir.team.ProjectTeam;
import com.datasoft.uir.ticket.action.ActionRunner.Ask;
import com.datasoft.uir.ticket.domain.InfoRequestKind;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketInfoRequest;
import com.datasoft.uir.ticket.domain.TicketInfoRequestRepository;
import com.datasoft.uir.ticket.domain.TicketReturn;
import com.datasoft.uir.ticket.domain.TicketReturnRepository;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Sending to Datasoft, and what the Issue Analyzer does with it (UC10, UC12 and the first half of UC13). */
@Service
@Transactional
public class IntakeService {

    private final ActionRunner runner;
    private final Coverage coverage;
    private final ClientProductRepository products;
    private final TicketInfoRequestRepository questions;
    private final TicketDisputeRepository disputes;
    private final TicketReturnRepository returns;
    private final AppUserRepository users;
    private final Backups backups;
    private final DeadlineService deadlines;
    private final FileService files;
    private final EntityManager em;

    public IntakeService(ActionRunner runner, Coverage coverage, ClientProductRepository products, TicketInfoRequestRepository questions,
            TicketDisputeRepository disputes, TicketReturnRepository returns, AppUserRepository users, Backups backups, DeadlineService deadlines, FileService files, EntityManager em) {
        this.runner = runner;
        this.coverage = coverage;
        this.products = products;
        this.questions = questions;
        this.disputes = disputes;
        this.returns = returns;
        this.users = users;
        this.backups = backups;
        this.deadlines = deadlines;
        this.files = files;
        this.em = em;
    }

    // ---- send (5.4)

    /** The first reason why this ticket cannot go to Datasoft with this product, or null. The window before sending shows the same. */
    @Transactional(readOnly = true)
    public ApiException whyNot(Ticket ticket, long clientProductId) {
        ClientProduct product = products.findById(clientProductId)
                .filter(row -> row.isActive() && row.getClient().getId().equals(ticket.getClient().getId())).orElse(null);
        if (product == null) {
            return broken("Please choose a product from the list.");
        }
        if (product.getProduct() == null) {
            return new ApiException(ErrorCode.PRODUCT_NOT_SUPPORTED,
                    "Datasoft does not support " + product.getName() + ". Please solve it inside, or choose another product.");
        }
        if (disputes.ofTicket(ticket.getId()).filter(dispute -> dispute.getFinalOwner() == ProblemOwner.CLIENT).isPresent()) {
            return new ApiException(ErrorCode.DISPUTE_DECIDED, "It was decided that " + ticket.getClient().getName() + " solves this ticket.");
        }
        List<String> missing = coverage.missing(ticket.getClient().getId(), clientProductId);
        return missing.isEmpty() ? null : new ApiException(ErrorCode.CLIENT_NOT_READY,
                "Datasoft cannot take this ticket yet. Still missing: " + String.join(" and ", missing) + ". Please ask your administrator.");
    }

    public void sendToDatasoft(Ask ask, long clientProductId, String summary) {
        runner.act(ask, TicketAction.SEND_TO_DATASOFT, step -> {
            Ticket ticket = step.ticket;
            ApiException problem = whyNot(ticket, clientProductId);
            if (problem != null) {
                throw problem;
            }
            AppUser main = coverage.mainAnalyzer(ticket.getClient().getId()).orElseThrow();
            AppUser analyzer = users.backupOnLeave(main.getId(), backups.today()).orElse(main);
            questions.open(ticket.getId(), InfoRequestKind.REPORTER).ifPresent(row -> row.setAnsweredAt(step.now));
            ticket.setClientProduct(products.findById(clientProductId).orElseThrow());
            ticket.setRoute(TicketRoute.DATASOFT_DEV);
            step.moveTo(TicketStatus.WITH_DATASOFT);
            ticket.setSentToDatasoftAt(step.now);
            ticket.setAnalyzer(analyzer);
            ticket.setDatasoftSummary(summary == null || summary.isBlank() ? null : summary.strip());
            clearDatasoftPeople(ticket);
            step.history(Visibility.BOTH, Texts.all("Sent it to Datasoft"));
            step.needs(analyzer, "New ticket from " + ticket.getClient().getName() + ": " + ticket.getTicketNo(), ticket.getReportedUrgency() == Priority.CRITICAL);
            step.inform(ticket.getReporter(), "With Datasoft: " + ticket.getTicketNo());
        });
    }

    static void clearDatasoftPeople(Ticket ticket) {
        ticket.setTeam(null);
        ticket.setPm(null);
        ticket.setGeneralAdmin(null);
        ticket.setPmCheckPending(false);
    }

    // ---- route (UC12)

    public void routeToPm(Ask ask, long teamId, long pmId, String note) {
        runner.act(ask, TicketAction.ROUTE_TO_PM, step -> {
            Ticket ticket = step.ticket;
            TeamOfClient team = coverage.teams(ticket.getClient().getId(), ticket.getClientProduct().getId()).stream()
                    .filter(row -> row.teamId() == teamId && row.pmId() == pmId).findFirst()
                    .orElseThrow(() -> broken("The PM must lead an active team of this client."));
            AppUser pm = giveToPm(step, team);
            ticket.setRoute(TicketRoute.DATASOFT_DEV);
            step.waitsAgain();
            step.note(Visibility.DATASOFT, note);
            step.history(Visibility.BOTH, new Texts("Accepted the ticket", null, "Sent it to " + pm.getFullName() + ", PM", null));
            step.needs(pm, "New ticket for " + team.teamName() + ": " + ticket.getTicketNo(), ticket.getReportedUrgency() == Priority.CRITICAL);
            step.inform(ticket.getSupervisor(), "Datasoft accepted " + ticket.getTicketNo());
        });
    }

    private AppUser giveToPm(Step step, TeamOfClient team) {
        AppUser pm = users.hold(team.pmId()).orElseThrow(() -> broken("This PM is turned off. Please choose someone else."));
        step.ticket.setPm(pm);
        step.ticket.setTeam(em.getReference(ProjectTeam.class, team.teamId()));
        return pm;
    }

    public void routeToGeneral(Ask ask, long datasoftAdminId, String note) {
        runner.act(ask, TicketAction.ROUTE_TO_GENERAL, step -> {
            Ticket ticket = step.ticket;
            AppUser admin = users.hold(datasoftAdminId).filter(user -> user.getRole() == Role.DATASOFT_ADMIN && user.getStatus() == UserStatus.ACTIVE)
                    .orElseThrow(() -> broken("Please choose an active Datasoft Administrator."));
            ticket.setGeneralAdmin(admin);
            ticket.setRoute(TicketRoute.DATASOFT_GENERAL);
            step.moveTo(TicketStatus.PLANNED);
            // Nobody picks a date here, so LOW gets the time of NORMAL (5.3).
            Priority priority = ticket.getReportedUrgency() == Priority.LOW ? Priority.NORMAL : ticket.getReportedUrgency();
            deadlines.start(ticket, priority, null, step.actor, step.now, null);
            step.note(Visibility.DATASOFT, note);
            step.history(Visibility.BOTH, new Texts("Accepted the request", null, "Sent it to " + admin.getFullName() + ". No coding is needed", null));
            step.needs(admin, "New general request: " + ticket.getTicketNo(), priority == Priority.CRITICAL);
            step.inform(ticket.getSupervisor(), "Datasoft accepted " + ticket.getTicketNo());
        });
    }

    // ---- questions to the client

    public void askClient(Ask ask, String question) {
        runner.act(ask, TicketAction.ASK_CLIENT, step -> {
            Ticket ticket = step.ticket;
            TicketInfoRequest row = new TicketInfoRequest();
            row.setTicket(ticket);
            row.setKind(InfoRequestKind.CLIENT);
            row.setQuestion(question.strip());
            row.setAskedBy(step.actor);
            row.setAskedAt(step.now);
            em.persist(row);
            ticket.setStatusBeforeWait(ticket.getStatus());
            step.moveTo(TicketStatus.WAITING_FOR_CLIENT);
            deadlines.pause(ticket, step.now);
            // Without the question: the Root User and the Internal Solver do not get it (11.2).
            step.history(Visibility.BOTH, Texts.all("Asked the client for more details. The clock stopped"));
            step.needs(ticket.getSupervisor(), "Datasoft needs details: " + ticket.getTicketNo());
            step.inform(ticket.getPm(), "Waiting for the client: " + ticket.getTicketNo());
            step.inform(ticket.getGeneralAdmin(), "Waiting for the client: " + ticket.getTicketNo());
        });
    }

    public void answerClient(Ask ask, String answer, List<Long> fileIds) {
        runner.act(ask, TicketAction.ANSWER_CLIENT, step -> {
            Ticket ticket = step.ticket;
            TicketInfoRequest row = questions.open(ticket.getId(), InfoRequestKind.CLIENT).orElseThrow();
            row.setAnswer(answer.strip());
            row.setAnsweredBy(step.actor);
            row.setAnsweredAt(step.now);
            files.attachToQuestion(files.take(fileIds, step.actor.getId()), row);
            step.moveTo(ticket.getStatusBeforeWait());
            ticket.setStatusBeforeWait(null);
            deadlines.resume(ticket, step.now);
            step.history(Visibility.BOTH, Texts.all("Sent the details. The clock started again"));
            step.needs(ticket.getAnalyzer(), ticket.getClient().getName() + " answered: " + ticket.getTicketNo());
            step.inform(ticket.getPm(), "The details are here: " + ticket.getTicketNo());
            step.inform(ticket.getGeneralAdmin(), "The details are here: " + ticket.getTicketNo());
        });
    }

    // ---- return, accept, disagree (UC13)

    public void returnTicket(Ask ask, String reason, List<Long> fileIds) {
        runner.act(ask, TicketAction.RETURN, step -> {
            Ticket ticket = step.ticket;
            List<Attachment> proof = proof(fileIds, step);
            TicketReturn row = new TicketReturn();
            row.setTicket(ticket);
            row.setReason(reason.strip());
            row.setReturnedBy(step.actor);
            row.setReturnedAt(step.now);
            em.persist(row);
            files.attachToReturn(proof, row);
            step.moveTo(TicketStatus.RETURNED);
            ticket.setRoute(TicketRoute.INTERNAL);
            clearDatasoftPeople(ticket);
            step.history(Visibility.BOTH, Texts.all("Returned it with a reason and proof"));
            step.needs(ticket.getSupervisor(), "Datasoft returned " + ticket.getTicketNo());
        });
    }

    private List<Attachment> proof(List<Long> fileIds, Step step) {
        List<Attachment> proof = files.take(fileIds, step.actor.getId());
        if (proof.isEmpty()) {
            throw broken("Please add at least one file as proof.");
        }
        return proof;
    }

    public void acceptReturn(Ask ask) {
        runner.act(ask, TicketAction.ACCEPT_RETURN, step -> {
            Ticket ticket = step.ticket;
            disputes.ofTicket(ticket.getId()).filter(dispute -> dispute.getStage() != DisputeStage.RESOLVED).ifPresent(dispute -> {
                dispute.setStage(DisputeStage.RESOLVED);
                dispute.setFinalOwner(ProblemOwner.CLIENT);
                dispute.setFinalNote("The client accepted the answer of Datasoft.");
                boolean same = dispute.getProposedBy() != null && dispute.getProposedBy().getId().equals(step.actor.getId());
                dispute.setResolvedBy(same ? null : step.actor);
                dispute.setResolvedAt(step.now);
            });
            step.moveTo(TicketStatus.IN_REVIEW);
            step.history(Visibility.BOTH, Texts.all("Accepted the answer. We solve it inside"));
            step.inform(ticket.getAnalyzer(), ticket.getClient().getName() + " accepted: " + ticket.getTicketNo());
        });
    }

    public void disagree(Ask ask, String reason, List<Long> fileIds, boolean stopsOurBusiness) {
        runner.act(ask, TicketAction.DISAGREE, step -> {
            Ticket ticket = step.ticket;
            List<Attachment> proof = proof(fileIds, step);
            boolean goesOn = stopsOurBusiness || ticket.getReportedUrgency() == Priority.CRITICAL;
            TicketDispute dispute = new TicketDispute();
            dispute.setTicket(ticket);
            dispute.setTicketReturn(returns.newest(ticket.getId()).orElseThrow());
            dispute.setStage(DisputeStage.RECHECK);
            dispute.setContinueWork(goesOn);
            dispute.setClientReason(reason.strip());
            dispute.setOpenedBy(step.actor);
            dispute.setOpenedAt(step.now);
            em.persist(dispute);
            files.attachToDispute(proof, dispute);
            step.moveTo(TicketStatus.WITH_DATASOFT);
            ticket.setRoute(TicketRoute.DATASOFT_DEV);
            step.history(Visibility.BOTH, Texts.all("Disagreed and added proof" + (goesOn ? ". The problem is stopping the business, so the work goes on" : "")));
            step.needs(ticket.getAnalyzer(), ticket.getClient().getName() + " disagrees: " + ticket.getTicketNo());
            if (goesOn) {
                // Finding out whose fault it is can wait (UC13).
                coverage.suggested(ticket.getClient().getId(), ticket.getClientProduct().getId()).ifPresent(team ->
                        step.needs(giveToPm(step, team), "Start now, the business of the client is stopped: " + ticket.getTicketNo(), true));
            }
        });
    }
}
