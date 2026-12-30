package com.datasoft.uir.ticket.action;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.file.FileService;
import com.datasoft.uir.notification.Notifier;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.access.TicketAccess;
import com.datasoft.uir.ticket.domain.CloseReason;
import com.datasoft.uir.ticket.domain.InfoRequestKind;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketInfoRequest;
import com.datasoft.uir.ticket.domain.TicketInfoRequestRepository;
import com.datasoft.uir.ticket.domain.TicketRepository;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Every change of a ticket goes through here (section 5). Only this package changes ticket.status. */
@Service
@Transactional
public class TicketActionService {

    private final TicketRepository tickets;
    private final TicketAccess access;
    private final ActionRules rules;
    private final TicketInfoRequestRepository questions;
    private final AppUserRepository users;
    private final DeadlineService deadlines;
    private final FileService files;
    private final Notifier notifier;
    private final EntityManager em;
    private final Clock clock;

    public TicketActionService(TicketRepository tickets, TicketAccess access, ActionRules rules, TicketInfoRequestRepository questions,
            AppUserRepository users, DeadlineService deadlines, FileService files, Notifier notifier, EntityManager em, Clock clock) {
        this.tickets = tickets;
        this.access = access;
        this.rules = rules;
        this.questions = questions;
        this.users = users;
        this.deadlines = deadlines;
        this.files = files;
        this.notifier = notifier;
        this.em = em;
        this.clock = clock;
    }

    /** What every request for an action has. */
    public record Ask(CurrentUser me, String ticketNo, long expectedVersion, String adminReason) {
    }

    /** The same checks in the same order for every action: can they see it, is it the newest version, may they do it now. */
    private void act(Ask ask, TicketAction action, Consumer<Step> work) {
        // First of all, so everything that is read after this is the newest.
        Ticket ticket = tickets.lockByNo(ask.ticketNo()).orElseThrow(TicketAccess::notFound);
        Reader reader = access.reader(ask.me());
        if (!access.canSee(reader, ticket)) {
            throw TicketAccess.notFound();
        }
        if (ticket.getVersion() != ask.expectedVersion()) {
            throw new ApiException(ErrorCode.STALE_TICKET, "Someone changed this ticket. We loaded it again. Please check it and try once more.");
        }
        rules.check(action, reader, ticket);
        String reason = ask.adminReason() == null || ask.adminReason().isBlank() ? null : ask.adminReason().strip();
        if (reader.isOverallAdmin() && reason == null) {
            throw broken("Please write a reason. It is saved in the history with your name.");
        }
        Step step = new Step(em, notifier, action, ticket, reader, users.findById(ask.me().id()).orElseThrow(), clock.instant(),
                reader.isOverallAdmin() ? reason : null);
        work.accept(step);
        em.flush();
        // Also when only other tables changed, for example a question. An old page must never win.
        em.lock(ticket, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
    }

    // ---- check a new problem (UC8)

    public void startReview(Ask ask) {
        act(ask, TicketAction.START_REVIEW, step -> {
            step.moveTo(TicketStatus.IN_REVIEW);
            step.ticket.setReviewedAt(step.now);
            step.history(Visibility.CLIENT, Texts.all("Opened the ticket"));
            step.inform(step.ticket.getReporter(), step.actorFirstName() + " checks your ticket: " + step.ticket.getTicketNo());
        });
    }

    public void askReporter(Ask ask, String question) {
        act(ask, TicketAction.ASK_REPORTER, step -> {
            TicketInfoRequest row = new TicketInfoRequest();
            row.setTicket(step.ticket);
            row.setKind(InfoRequestKind.REPORTER);
            row.setQuestion(question.strip());
            row.setAskedBy(step.actor);
            row.setAskedAt(step.now);
            em.persist(row);
            step.waitsAgain();
            step.history(Visibility.CLIENT, Texts.all("Asked for more details: " + question.strip()));
            step.needs(step.ticket.getReporter(), step.actorFirstName() + " needs more details: " + step.ticket.getTicketNo());
        });
    }

    public void answerReporter(Ask ask, String answer, List<Long> fileIds) {
        act(ask, TicketAction.ANSWER_REPORTER, step -> {
            TicketInfoRequest row = questions.open(step.ticket.getId(), InfoRequestKind.REPORTER).orElseThrow();
            row.setAnswer(answer.strip());
            row.setAnsweredBy(step.actor);
            row.setAnsweredAt(step.now);
            files.attachToQuestion(files.take(fileIds, step.actor.getId()), row);
            step.waitsAgain();
            step.history(Visibility.CLIENT, Texts.all("Answered: " + answer.strip()));
            step.needs(step.ticket.getSupervisor(), step.actorFirstName() + " answered: " + step.ticket.getTicketNo());
        });
    }

    public void solveMyself(Ask ask, Priority priority, Instant dueAt) {
        act(ask, TicketAction.SOLVE_MYSELF, step -> {
            // The Overall Administrator does it for the supervisor.
            AppUser solver = step.reader.isOverallAdmin() ? step.ticket.getSupervisor() : step.actor;
            step.ticket.setInternalSolver(solver);
            step.ticket.setInternalStartedAt(step.now);
            startInsideWork(step, priority, dueAt);
            step.history(Visibility.CLIENT, Texts.all(step.reader.isOverallAdmin() ? solver.getFullName() + " is solving it" : "Is solving it"));
            step.inform(step.ticket.getReporter(), Step.firstName(solver) + " is solving it: " + step.ticket.getTicketNo());
            step.needs(solver, "Please solve " + step.ticket.getTicketNo());
        });
    }

    public void assignSolver(Ask ask, long solverId, Priority priority, Instant dueAt, String note) {
        act(ask, TicketAction.ASSIGN_SOLVER, step -> {
            AppUser solver = colleague(step.ticket, solverId, Role.INTERNAL_SOLVER, "Please choose an active Internal Solver of your company.");
            step.ticket.setInternalSolver(solver);
            step.ticket.setInternalStartedAt(null);
            startInsideWork(step, priority, dueAt);
            step.note(Visibility.CLIENT, note);
            String more = note == null || note.isBlank() ? "" : ": " + note.strip();
            step.history(Visibility.CLIENT, Texts.inside("Gave it to our own team", "Gave it to " + solver.getFullName() + more));
            step.needs(solver, step.actorFirstName() + " gave you " + step.ticket.getTicketNo());
            step.inform(step.ticket.getReporter(), "With our own team: " + step.ticket.getTicketNo());
        });
    }

    private void startInsideWork(Step step, Priority priority, Instant dueAt) {
        questionIsNotNeeded(step);
        step.moveTo(TicketStatus.WITH_INTERNAL_SOLVER);
        deadlines.start(step.ticket, priority, dueAt, step.actor, step.now, null);
    }

    /** The supervisor goes on without the answer. An open question would block the next one. */
    private void questionIsNotNeeded(Step step) {
        questions.open(step.ticket.getId(), InfoRequestKind.REPORTER).ifPresent(row -> row.setAnsweredAt(step.now));
    }

    public void reject(Ask ask, String reason) {
        act(ask, TicketAction.REJECT, step -> {
            questionIsNotNeeded(step);
            step.moveTo(TicketStatus.CLOSED);
            step.ticket.setCloseReason(CloseReason.REJECTED);
            step.ticket.setClosedAt(step.now);
            step.history(Visibility.CLIENT, Texts.all("Rejected it: " + reason.strip()));
            step.inform(step.ticket.getReporter(), "Rejected: " + step.ticket.getTicketNo());
        });
    }

    public void reassignSupervisor(Ask ask, long supervisorId) {
        act(ask, TicketAction.REASSIGN_SUPERVISOR, step -> {
            AppUser old = step.ticket.getSupervisor();
            AppUser next = colleague(step.ticket, supervisorId, Role.CLIENT_SUPERVISOR, "Please choose another active supervisor of the same company.");
            if (next.getId().equals(old.getId())) {
                throw broken("This person has the ticket already.");
            }
            step.ticket.setSupervisor(next);
            step.waitsAgain();
            step.history(Visibility.CLIENT, Texts.inside("Passed it to another supervisor", "Passed it from " + old.getFullName() + " to " + next.getFullName()));
            step.needs(next, "You have a new ticket: " + step.ticket.getTicketNo());
            step.inform(old, step.ticket.getTicketNo() + " is passed to " + next.getFullName());
        });
    }

    private AppUser colleague(Ticket ticket, long userId, Role role, String problem) {
        return users.hold(userId).filter(user -> user.getRole() == role && user.getStatus() == UserStatus.ACTIVE
                && user.getClient() != null && Objects.equals(user.getClient().getId(), ticket.getClient().getId())).orElseThrow(() -> broken(problem));
    }

    /** A note stays on the side of its writer. */
    public void addNote(Ask ask, Visibility visibility, String text) {
        act(ask, TicketAction.ADD_NOTE, step -> {
            if (!notesOf(step.reader).contains(visibility)) {
                throw broken("You cannot write a note for these readers.");
            }
            step.note(visibility, text);
            boolean ofClient = visibility == Visibility.CLIENT;
            step.history(visibility, new Texts("Added a note", ofClient ? "Added a note: " + text.strip() : null, ofClient ? null : "Added a note: " + text.strip(), null));
        });
    }

    private static List<Visibility> notesOf(Reader reader) {
        return switch (reader.role()) {
            case ROOT_USER -> List.of();
            case CLIENT_SUPERVISOR, INTERNAL_SOLVER, CLIENT_ADMIN -> List.of(Visibility.CLIENT);
            case ISSUE_ANALYZER, DATASOFT_ADMIN -> List.of(Visibility.DATASOFT);
            case PROJECT_MANAGER, DEVELOPER -> List.of(Visibility.DATASOFT, Visibility.PM_TEAM);
            case OVERALL_ADMIN -> List.of(Visibility.CLIENT, Visibility.DATASOFT, Visibility.PM_TEAM);
        };
    }

    // ---- solve it inside (UC9)

    public void startInside(Ask ask) {
        act(ask, TicketAction.START_INSIDE, step -> {
            step.ticket.setInternalStartedAt(step.now);
            step.history(Visibility.CLIENT, Texts.all("Started working"));
            step.inform(step.ticket.getSupervisor(), step.actorFirstName() + " started: " + step.ticket.getTicketNo());
        });
    }

    public void holdInside(Ask ask, String reason) {
        act(ask, TicketAction.HOLD_INSIDE, step -> {
            step.moveTo(TicketStatus.ON_HOLD);
            step.ticket.setHoldReasonText(reason.strip());
            step.history(Visibility.CLIENT, Texts.inside("Put it on hold", "Put it on hold: " + reason.strip()));
            step.inform(step.ticket.getSupervisor(), "On hold: " + step.ticket.getTicketNo());
        });
    }

    public void resumeInside(Ask ask) {
        act(ask, TicketAction.RESUME_INSIDE, step -> {
            step.moveTo(TicketStatus.WITH_INTERNAL_SOLVER);
            step.ticket.setHoldReasonText(null);
            if (step.ticket.getInternalStartedAt() == null) {
                step.ticket.setInternalStartedAt(step.now);
            }
            step.history(Visibility.CLIENT, Texts.all("Started again"));
            step.inform(step.ticket.getSupervisor(), "Work goes on: " + step.ticket.getTicketNo());
        });
    }

    public void solveInside(Ask ask, String solutionNote) {
        act(ask, TicketAction.SOLVE_INSIDE, step -> {
            step.moveTo(TicketStatus.SOLVED);
            step.ticket.setHoldReasonText(null);
            step.ticket.setSolutionNote(solutionNote.strip());
            step.ticket.setSolvedAt(step.now);
            step.ticket.setReporterFeedback(null);
            deadlines.finish(step.ticket, step.now);
            deadlines.startClosing(step.ticket, step.now);
            step.history(Visibility.CLIENT, Texts.all("Marked it as solved: " + solutionNote.strip()));
            step.needs(step.ticket.getReporter(), "Please check the fix: " + step.ticket.getTicketNo());
            step.inform(step.ticket.getSupervisor(), step.actorFirstName() + " solved " + step.ticket.getTicketNo());
        });
    }

    public void sendBack(Ask ask, String note) {
        act(ask, TicketAction.SEND_BACK, step -> {
            step.moveTo(TicketStatus.IN_REVIEW);
            step.ticket.setInternalSolver(null);
            step.ticket.setInternalStartedAt(null);
            step.ticket.setHoldReasonText(null);
            deadlines.cancel(step.ticket, step.now);
            step.note(Visibility.CLIENT, note);
            step.history(Visibility.CLIENT, Texts.inside("Sent it back to the supervisor", "Sent it back: " + note.strip()));
            step.needs(step.ticket.getSupervisor(), step.actorFirstName() + " sent back " + step.ticket.getTicketNo());
        });
    }

    private static ApiException broken(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }
}
