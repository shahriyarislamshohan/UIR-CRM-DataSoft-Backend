package com.datasoft.uir.ticket.action;

import static com.datasoft.uir.ticket.domain.TicketStatus.IN_PROGRESS;
import static com.datasoft.uir.ticket.domain.TicketStatus.IN_REVIEW;
import static com.datasoft.uir.ticket.domain.TicketStatus.NEW;
import static com.datasoft.uir.ticket.domain.TicketStatus.ON_HOLD;
import static com.datasoft.uir.ticket.domain.TicketStatus.PLANNED;
import static com.datasoft.uir.ticket.domain.TicketStatus.RETURNED;
import static com.datasoft.uir.ticket.domain.TicketStatus.WAITING_FOR_CLIENT;
import static com.datasoft.uir.ticket.domain.TicketStatus.WITH_DATASOFT;
import static com.datasoft.uir.ticket.domain.TicketStatus.WITH_INTERNAL_SOLVER;

import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.dispute.DisputeStage;
import com.datasoft.uir.dispute.ProblemOwner;
import com.datasoft.uir.dispute.TicketDispute;
import com.datasoft.uir.dispute.TicketDisputeRepository;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.domain.CloseReason;
import com.datasoft.uir.ticket.domain.InfoRequestKind;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketInfoRequestRepository;
import com.datasoft.uir.ticket.domain.TicketRatingRepository;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

/**
 * Who may do which action, and when (5.2 and 5.3). The buttons on the page and the check before every action use this one
 * table. An action without a line here is not built yet.
 */
@Component
public class ActionRules {

    /** What a rule may need to know, besides the ticket. */
    record Facts(Ticket ticket, boolean reporterIsAsked, TicketDispute dispute, boolean canReopen, boolean rated) {

        boolean disputeIsAt(DisputeStage stage) {
            return dispute != null && dispute.getStage() == stage;
        }

        boolean disputeIsOpen() {
            return dispute != null && dispute.getStage() != DisputeStage.RESOLVED;
        }

        boolean decidedFor(ProblemOwner owner) {
            return dispute != null && dispute.getFinalOwner() == owner;
        }
    }

    /** The relation to the ticket. The Overall Administrator does not need one. */
    private enum Who {
        REPORTER((reader, facts) -> reader.role() == Role.ROOT_USER && reader.is(facts.ticket().getReporter())),
        SUPERVISOR((reader, facts) -> reader.role() == Role.CLIENT_SUPERVISOR && reader.is(facts.ticket().getSupervisor())),
        /** The person who reported it, or the supervisor. Each needs the right of the own role. */
        REPORTER_OR_SUPERVISOR((reader, facts) -> (REPORTER.fits.test(reader, facts) && reader.may("TICKET_CREATE"))
                || (SUPERVISOR.fits.test(reader, facts) && reader.may("TICKET_REVIEW"))),
        /** An Internal Solver, or a supervisor who solves it. */
        SOLVER((reader, facts) -> reader.ofClient() && reader.is(facts.ticket().getInternalSolver())),
        DATASOFT_ADMIN((reader, facts) -> reader.role() == Role.DATASOFT_ADMIN),
        /** The administrator who got this general request. */
        GENERAL_ADMIN((reader, facts) -> reader.role() == Role.DATASOFT_ADMIN && reader.is(facts.ticket().getGeneralAdmin())),
        /** Only developers who work on the ticket can see it. TicketAccess checked it already. */
        DEVELOPER((reader, facts) -> reader.role() == Role.DEVELOPER),
        /** Only by the Overall Administrator, who needs no relation. */
        NOBODY_ELSE((reader, facts) -> false),
        /** Every Analyzer who is linked to the client. TicketAccess checked the link already. */
        ANALYZER((reader, facts) -> reader.role() == Role.ISSUE_ANALYZER),
        PM((reader, facts) -> reader.role() == Role.PROJECT_MANAGER && reader.is(facts.ticket().getPm())),
        /** Who planned it: the PM, or the administrator of a general request. */
        PLANNER((reader, facts) -> facts.ticket().getRoute() == TicketRoute.DATASOFT_GENERAL ? GENERAL_ADMIN.fits.test(reader, facts) && reader.may("TICKET_GENERAL")
                : PM.fits.test(reader, facts) && reader.may("TICKET_PLAN")),
        /** The PM who was asked for an opinion in the dispute. */
        ASKED_PM((reader, facts) -> reader.role() == Role.PROJECT_MANAGER && facts.dispute() != null && reader.is(facts.dispute().getRecheckPm())),
        /** An administrator of one side. The permission alone is not enough: a supervisor is a party in the dispute. */
        DECIDER((reader, facts) -> reader.role() == Role.CLIENT_ADMIN || reader.role() == Role.DATASOFT_ADMIN),
        /** Nobody confirms a proposal of the own side, and never the own one. */
        OTHER_SIDE((reader, facts) -> (reader.isOverallAdmin() || DECIDER.fits.test(reader, facts))
                && (facts.dispute() == null || facts.dispute().getProposedBy() == null || isOtherSide(reader, facts.dispute().getProposedBy()))),
        CLIENT_ADMIN((reader, facts) -> reader.role() == Role.CLIENT_ADMIN),
        /** Everyone who can see the ticket, except the Root User, who cannot read notes either. */
        NOTE_READER((reader, facts) -> reader.role() != Role.ROOT_USER);

        private final BiPredicate<Reader, Facts> fits;

        Who(BiPredicate<Reader, Facts> fits) {
            this.fits = fits;
        }
    }

    /** permission is null when the role alone decides. */
    private record Rule(Who who, String permission, Set<TicketStatus> from, Predicate<Facts> also) {
    }

    private static final Map<TicketAction, Rule> RULES = new EnumMap<>(TicketAction.class);

    private static void rule(TicketAction action, Who who, String permission, Set<TicketStatus> from, Predicate<Facts> also) {
        RULES.put(action, new Rule(who, permission, from, also));
    }

    /** The Overall Administrator counts as Datasoft here, so nothing is ever decided without the client (D9). */
    private static boolean isOtherSide(Reader reader, AppUser proposer) {
        return (proposer.getClient() == null) == reader.ofClient();
    }

    /** Every action of Datasoft needs a route that is not INTERNAL. Otherwise an Analyzer could act on a ticket that went back (5.1). */
    private static boolean atDatasoft(Facts facts) {
        return facts.ticket().getRoute() != TicketRoute.INTERNAL;
    }

    private static boolean withThePm(Facts facts) {
        return facts.ticket().getRoute() == TicketRoute.DATASOFT_DEV && facts.ticket().getPm() != null;
    }

    private static boolean general(Facts facts) {
        return facts.ticket().getRoute() == TicketRoute.DATASOFT_GENERAL;
    }

    /** Not with a PM, and nobody waits for a recheck. */
    private static boolean withTheAnalyzer(Facts facts) {
        return atDatasoft(facts) && facts.ticket().getPm() == null && !facts.disputeIsOpen();
    }

    /** When the business of the client is stopped, someone must work on it also during the dispute (UC13). */
    private static boolean needsPm(Facts facts) {
        return withTheAnalyzer(facts) || (atDatasoft(facts) && facts.ticket().getPm() == null && facts.dispute().isContinueWork());
    }

    /** Right after the return, or at any time before the decision (5.5, step 5). */
    private static boolean canAccept(Facts facts) {
        return facts.disputeIsOpen() || (inside(facts) && facts.ticket().getStatus() == RETURNED);
    }

    /** Every inside action needs the route INTERNAL, because ON_HOLD is used by both sides (5.1). */
    private static boolean inside(Facts facts) {
        return facts.ticket().getRoute() == TicketRoute.INTERNAL;
    }

    static {
        Set<TicketStatus> review = EnumSet.of(IN_REVIEW);
        Set<TicketStatus> work = EnumSet.of(WITH_INTERNAL_SOLVER, ON_HOLD);
        rule(TicketAction.START_REVIEW, Who.SUPERVISOR, "TICKET_REVIEW", EnumSet.of(NEW), ActionRules::inside);
        rule(TicketAction.ASK_REPORTER, Who.SUPERVISOR, "TICKET_REVIEW", review, facts -> inside(facts) && !facts.reporterIsAsked());
        rule(TicketAction.ANSWER_REPORTER, Who.REPORTER, "TICKET_CREATE", review, facts -> inside(facts) && facts.reporterIsAsked());
        rule(TicketAction.SOLVE_MYSELF, Who.SUPERVISOR, "TICKET_SOLVE_INSIDE", review, ActionRules::inside);
        rule(TicketAction.ASSIGN_SOLVER, Who.SUPERVISOR, "TICKET_REVIEW", review, ActionRules::inside);
        rule(TicketAction.REJECT, Who.SUPERVISOR, "TICKET_REVIEW", review, ActionRules::inside);
        rule(TicketAction.START_INSIDE, Who.SOLVER, "TICKET_SOLVE_INSIDE", EnumSet.of(WITH_INTERNAL_SOLVER),
                facts -> inside(facts) && facts.ticket().getInternalStartedAt() == null);
        rule(TicketAction.HOLD_INSIDE, Who.SOLVER, "TICKET_SOLVE_INSIDE", EnumSet.of(WITH_INTERNAL_SOLVER), ActionRules::inside);
        rule(TicketAction.RESUME_INSIDE, Who.SOLVER, "TICKET_SOLVE_INSIDE", EnumSet.of(ON_HOLD), ActionRules::inside);
        rule(TicketAction.SOLVE_INSIDE, Who.SOLVER, "TICKET_SOLVE_INSIDE", work, ActionRules::inside);
        rule(TicketAction.SEND_BACK, Who.SOLVER, "TICKET_SOLVE_INSIDE", work, ActionRules::inside);
        rule(TicketAction.REASSIGN_SUPERVISOR, Who.CLIENT_ADMIN, null, EnumSet.complementOf(EnumSet.of(TicketStatus.CLOSED)), facts -> true);
        // After the problem is solved (5.6)
        Set<TicketStatus> solved = EnumSet.of(TicketStatus.SOLVED);
        Set<TicketStatus> closed = EnumSet.of(TicketStatus.CLOSED);
        rule(TicketAction.FEEDBACK_WORKS, Who.REPORTER, "TICKET_CREATE", solved, facts -> facts.ticket().getReporterFeedback() == null);
        rule(TicketAction.FEEDBACK_NOT_WORKING, Who.REPORTER_OR_SUPERVISOR, null, solved, facts -> true);
        rule(TicketAction.CONFIRM_CLOSE, Who.SUPERVISOR, "TICKET_CLOSE", solved, facts -> true);
        rule(TicketAction.REOPEN, Who.REPORTER_OR_SUPERVISOR, null, closed, Facts::canReopen);
        rule(TicketAction.RATE, Who.REPORTER, "TICKET_CREATE", closed, facts -> !facts.rated() && facts.ticket().getCloseReason() != CloseReason.REJECTED);
        // Datasoft (5.3 and 5.5)
        Set<TicketStatus> arrived = EnumSet.of(WITH_DATASOFT);
        Set<TicketStatus> notClosed = EnumSet.complementOf(EnumSet.of(TicketStatus.CLOSED));
        rule(TicketAction.SEND_TO_DATASOFT, Who.SUPERVISOR, "TICKET_REVIEW", review, facts -> inside(facts) && !facts.decidedFor(ProblemOwner.CLIENT));
        rule(TicketAction.ANSWER_CLIENT, Who.SUPERVISOR, "TICKET_REVIEW", EnumSet.of(WAITING_FOR_CLIENT), ActionRules::atDatasoft);
        rule(TicketAction.ACCEPT_RETURN, Who.SUPERVISOR, "TICKET_REVIEW", EnumSet.complementOf(EnumSet.of(TicketStatus.SOLVED, TicketStatus.CLOSED)),
                ActionRules::canAccept);
        rule(TicketAction.DISAGREE, Who.SUPERVISOR, "TICKET_REVIEW", EnumSet.of(RETURNED), facts -> inside(facts) && facts.dispute() == null);
        rule(TicketAction.ROUTE_TO_PM, Who.ANALYZER, "TICKET_ANALYZE", arrived, ActionRules::needsPm);
        rule(TicketAction.ROUTE_TO_GENERAL, Who.ANALYZER, "TICKET_ANALYZE", arrived, ActionRules::withTheAnalyzer);
        rule(TicketAction.ASK_CLIENT, Who.ANALYZER, "TICKET_ANALYZE", EnumSet.of(WITH_DATASOFT, PLANNED, IN_PROGRESS, ON_HOLD), ActionRules::atDatasoft);
        rule(TicketAction.RETURN, Who.ANALYZER, "TICKET_ANALYZE", arrived, facts -> withTheAnalyzer(facts) && !facts.decidedFor(ProblemOwner.DATASOFT));
        rule(TicketAction.PLAN, Who.PM, "TICKET_PLAN", arrived, ActionRules::withThePm);
        Set<TicketStatus> open = EnumSet.of(PLANNED, IN_PROGRESS, ON_HOLD);
        rule(TicketAction.PM_SEND_BACK, Who.PM, "TICKET_PLAN", EnumSet.of(WITH_DATASOFT, PLANNED, IN_PROGRESS, ON_HOLD), ActionRules::withThePm);
        rule(TicketAction.CHANGE_ASSIGNEES, Who.PM, "TICKET_PLAN", open, ActionRules::withThePm);
        rule(TicketAction.CHANGE_DEADLINE, Who.PLANNER, null, open, ActionRules::atDatasoft);
        rule(TicketAction.SET_WORK_STATUS, Who.DEVELOPER, "TICKET_DEVELOP", open, ActionRules::withThePm);
        rule(TicketAction.ASK_PM_FOR_HELP, Who.DEVELOPER, "TICKET_DEVELOP", open, ActionRules::withThePm);
        rule(TicketAction.APPROVE_FIX, Who.PM, "TICKET_PLAN", EnumSet.of(IN_PROGRESS), facts -> withThePm(facts) && facts.ticket().isPmCheckPending());
        rule(TicketAction.REJECT_FIX, Who.PM, "TICKET_PLAN", EnumSet.of(IN_PROGRESS), facts -> withThePm(facts) && facts.ticket().isPmCheckPending());
        rule(TicketAction.START_GENERAL, Who.GENERAL_ADMIN, "TICKET_GENERAL", EnumSet.of(PLANNED, ON_HOLD), ActionRules::general);
        rule(TicketAction.HOLD_GENERAL, Who.GENERAL_ADMIN, "TICKET_GENERAL", EnumSet.of(IN_PROGRESS), ActionRules::general);
        rule(TicketAction.SOLVE_GENERAL, Who.GENERAL_ADMIN, "TICKET_GENERAL", open, ActionRules::general);
        rule(TicketAction.GENERAL_NEEDS_CODING, Who.GENERAL_ADMIN, "TICKET_GENERAL", open, ActionRules::general);
        rule(TicketAction.REASSIGN_ANALYZER, Who.DATASOFT_ADMIN, null, notClosed, facts -> facts.ticket().getAnalyzer() != null);
        rule(TicketAction.REASSIGN_PM, Who.DATASOFT_ADMIN, null, notClosed, facts -> facts.ticket().getPm() != null);
        // Moving the ticket during a dispute would decide it without the other side (D9).
        rule(TicketAction.ADMIN_SET_STATUS, Who.NOBODY_ELSE, null, notClosed, facts -> !facts.disputeIsOpen());
        // Also after the end: with "the work goes on", a ticket can be solved and closed before the dispute is over.
        Set<TicketStatus> all = EnumSet.allOf(TicketStatus.class);
        rule(TicketAction.DISPUTE_ASK_PM, Who.ANALYZER, "TICKET_ANALYZE", all,
                facts -> facts.disputeIsAt(DisputeStage.RECHECK) && facts.dispute().getPmOpinionAt() == null);
        rule(TicketAction.DISPUTE_PM_OPINION, Who.ASKED_PM, null, all,
                facts -> facts.disputeIsAt(DisputeStage.RECHECK) && facts.dispute().getPmAskedAt() != null && facts.dispute().getPmOpinionAt() == null);
        // While the client owes an answer, the result could not put the ticket anywhere.
        rule(TicketAction.DISPUTE_RECHECK, Who.ANALYZER, "TICKET_ANALYZE", EnumSet.complementOf(EnumSet.of(WAITING_FOR_CLIENT)),
                facts -> facts.disputeIsAt(DisputeStage.RECHECK) && facts.dispute().getPmOpinionAt() != null);
        rule(TicketAction.DISPUTE_PROPOSE, Who.DECIDER, "DISPUTE_DECIDE", all, facts -> facts.disputeIsAt(DisputeStage.ADMIN_DECISION));
        rule(TicketAction.DISPUTE_CONFIRM, Who.OTHER_SIDE, "DISPUTE_DECIDE", all,
                facts -> facts.disputeIsAt(DisputeStage.ADMIN_DECISION) && facts.dispute().getProposedAt() != null);
        rule(TicketAction.ADD_NOTE, Who.NOTE_READER, null, EnumSet.allOf(TicketStatus.class), facts -> true);
    }

    private final TicketInfoRequestRepository questions;
    private final TicketDisputeRepository disputes;
    private final TicketRatingRepository ratings;
    private final SettingsService settings;
    private final Clock clock;

    public ActionRules(TicketInfoRequestRepository questions, TicketDisputeRepository disputes, TicketRatingRepository ratings, SettingsService settings, Clock clock) {
        this.questions = questions;
        this.disputes = disputes;
        this.ratings = ratings;
        this.settings = settings;
        this.clock = clock;
    }

    private Facts facts(Ticket ticket) {
        boolean closed = ticket.getStatus() == TicketStatus.CLOSED;
        return new Facts(ticket, questions.open(ticket.getId(), InfoRequestKind.REPORTER).isPresent(), disputes.ofTicket(ticket.getId()).orElse(null),
                reopenDaysLeft(ticket).isPresent(), closed && ratings.existsById(ticket.getId()));
    }

    /** Whole days in the time of the office: 0 means that today is the last day. Empty when it is too late, or not closed. */
    public Optional<Integer> reopenDaysLeft(Ticket ticket) {
        if (ticket.getStatus() != TicketStatus.CLOSED) {
            return Optional.empty();
        }
        long passed = ChronoUnit.DAYS.between(LocalDate.ofInstant(ticket.getClosedAt(), settings.zone()), LocalDate.ofInstant(clock.instant(), settings.zone()));
        int left = (int) (settings.number(Setting.REOPEN_WINDOW_DAYS) - passed);
        return left < 0 ? Optional.empty() : Optional.of(left);
    }

    /** The buttons of this person, in the order of the enum. */
    public List<TicketAction> available(Reader reader, Ticket ticket) {
        Facts facts = facts(ticket);
        return RULES.keySet().stream().filter(action -> mayDo(RULES.get(action), reader, facts) && isPossible(RULES.get(action), facts)).toList();
    }

    /** The person can see the ticket, that is checked before. */
    void check(TicketAction action, Reader reader, Ticket ticket) {
        Rule rule = RULES.get(action);
        Facts facts = facts(ticket);
        if (!mayDo(rule, reader, facts)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You are not allowed to do this.");
        }
        if (action == TicketAction.SEND_TO_DATASOFT && facts.decidedFor(ProblemOwner.CLIENT)) {
            throw new ApiException(ErrorCode.DISPUTE_DECIDED, "It was decided that " + ticket.getClient().getName() + " solves this ticket.");
        }
        if (action == TicketAction.REOPEN && ticket.getStatus() == TicketStatus.CLOSED && !facts.canReopen()) {
            throw new ApiException(ErrorCode.REOPEN_WINDOW_PASSED,
                    "This ticket was closed more than " + settings.number(Setting.REOPEN_WINDOW_DAYS) + " days ago. Please report the problem again.");
        }
        if (action == TicketAction.RATE && ticket.getStatus() == TicketStatus.CLOSED && !isPossible(rule, facts)) {
            throw new ApiException(ErrorCode.ACTION_NOT_ALLOWED, facts.rated() ? "This ticket has its stars already." : "A rejected ticket gets no stars.");
        }
        if (!isPossible(rule, facts)) {
            throw ticket.getStatus() == TicketStatus.CLOSED
                    ? new ApiException(ErrorCode.TICKET_CLOSED, "This ticket is closed, so this is not possible any more.")
                    : new ApiException(ErrorCode.ACTION_NOT_ALLOWED, "This is not possible in the current status of the ticket.");
        }
    }

    private static boolean mayDo(Rule rule, Reader reader, Facts facts) {
        // Also the Overall Administrator cannot confirm the own proposal.
        return (reader.isOverallAdmin() && rule.who() != Who.OTHER_SIDE)
                || (rule.who().fits.test(reader, facts) && (rule.permission() == null || reader.may(rule.permission())));
    }

    private static boolean isPossible(Rule rule, Facts facts) {
        return rule.from().contains(facts.ticket().getStatus()) && rule.also().test(facts);
    }
}
