package com.datasoft.uir.ticket.action;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.live.Live;
import com.datasoft.uir.notification.Notifier;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.access.TicketAccess;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketRepository;
import com.datasoft.uir.user.AppUserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Runs one action. The same checks in the same order for all of them: can they see it, is it the newest version, may they do it now. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class ActionRunner {

    private final TicketRepository tickets;
    private final TicketAccess access;
    private final ActionRules rules;
    private final AppUserRepository users;
    private final Notifier notifier;
    private final Live live;
    private final EntityManager em;
    private final Clock clock;

    public ActionRunner(TicketRepository tickets, TicketAccess access, ActionRules rules, AppUserRepository users, Notifier notifier,
            Live live, EntityManager em, Clock clock) {
        this.tickets = tickets;
        this.access = access;
        this.rules = rules;
        this.users = users;
        this.notifier = notifier;
        this.live = live;
        this.em = em;
        this.clock = clock;
    }

    /** What every request for an action has. */
    public record Ask(CurrentUser me, String ticketNo, long expectedVersion, String adminReason) {
    }

    void act(Ask ask, TicketAction action, Consumer<Step> work) {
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
        live.ticketChanged(ticket.getTicketNo());
    }

    static ApiException broken(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }
}
