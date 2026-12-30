package com.datasoft.uir.ticket.action;

import static com.datasoft.uir.ticket.domain.TicketStatus.IN_REVIEW;
import static com.datasoft.uir.ticket.domain.TicketStatus.NEW;
import static com.datasoft.uir.ticket.domain.TicketStatus.ON_HOLD;
import static com.datasoft.uir.ticket.domain.TicketStatus.WITH_INTERNAL_SOLVER;

import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.domain.InfoRequestKind;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketInfoRequestRepository;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.user.Role;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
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
    record Facts(Ticket ticket, boolean reporterIsAsked) {
    }

    /** The relation to the ticket. The Overall Administrator does not need one. */
    private enum Who {
        REPORTER((reader, ticket) -> reader.role() == Role.ROOT_USER && reader.is(ticket.getReporter())),
        SUPERVISOR((reader, ticket) -> reader.role() == Role.CLIENT_SUPERVISOR && reader.is(ticket.getSupervisor())),
        /** An Internal Solver, or a supervisor who solves it. */
        SOLVER((reader, ticket) -> reader.ofClient() && reader.is(ticket.getInternalSolver())),
        CLIENT_ADMIN((reader, ticket) -> reader.role() == Role.CLIENT_ADMIN),
        /** Everyone who can see the ticket, except the Root User, who cannot read notes either. */
        NOTE_READER((reader, ticket) -> reader.role() != Role.ROOT_USER);

        private final BiPredicate<Reader, Ticket> fits;

        Who(BiPredicate<Reader, Ticket> fits) {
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
        rule(TicketAction.ADD_NOTE, Who.NOTE_READER, null, EnumSet.allOf(TicketStatus.class), facts -> true);
    }

    private final TicketInfoRequestRepository questions;

    public ActionRules(TicketInfoRequestRepository questions) {
        this.questions = questions;
    }

    private Facts facts(Ticket ticket) {
        return new Facts(ticket, questions.open(ticket.getId(), InfoRequestKind.REPORTER).isPresent());
    }

    /** The buttons of this person, in the order of the enum. */
    public List<TicketAction> available(Reader reader, Ticket ticket) {
        Facts facts = facts(ticket);
        return RULES.keySet().stream().filter(action -> mayDo(RULES.get(action), reader, ticket) && isPossible(RULES.get(action), facts)).toList();
    }

    /** The person can see the ticket, that is checked before. */
    void check(TicketAction action, Reader reader, Ticket ticket) {
        Rule rule = RULES.get(action);
        if (!mayDo(rule, reader, ticket)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You are not allowed to do this.");
        }
        if (!isPossible(rule, facts(ticket))) {
            throw ticket.getStatus() == TicketStatus.CLOSED
                    ? new ApiException(ErrorCode.TICKET_CLOSED, "This ticket is closed, so this is not possible any more.")
                    : new ApiException(ErrorCode.ACTION_NOT_ALLOWED, "This is not possible in the current status of the ticket.");
        }
    }

    private static boolean mayDo(Rule rule, Reader reader, Ticket ticket) {
        return reader.isOverallAdmin()
                || (rule.who().fits.test(reader, ticket) && (rule.permission() == null || reader.may(rule.permission())));
    }

    private static boolean isPossible(Rule rule, Facts facts) {
        return rule.from().contains(facts.ticket().getStatus()) && rule.also().test(facts);
    }
}
