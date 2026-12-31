package com.datasoft.uir.ticket.api;

/**
 * Tickets that belong together on a dashboard (section 12). The number on a card, the short list and the full list use the same condition, so
 * they always fit. Who may see a ticket is a different question: TicketAccess is always added. ":acting", ":now", ":dayStart" and ":dayEnd" are filled in by TicketReads.
 */
public enum TicketGroup {
    OPEN("t.status <> 'CLOSED'"),
    LATE(Late.CONDITION),
    /** The client: nobody has checked it, and no answer is missing. */
    TO_REVIEW("t.status IN ('NEW', 'IN_REVIEW') AND NOT EXISTS (SELECT 1 FROM TicketInfoRequest q WHERE q.ticket.id = t.id AND q.kind = 'REPORTER' AND q.answeredAt IS NULL)"),
    NOT_CHECKED("t.status IN ('NEW', 'IN_REVIEW') AND t.idleRemindedAt IS NOT NULL"),
    INSIDE("t.route = 'INTERNAL' AND t.status IN ('WITH_INTERNAL_SOLVER', 'ON_HOLD')"),
    AT_DATASOFT("t.route <> 'INTERNAL' AND t.status NOT IN ('SOLVED', 'CLOSED')"),
    CLIENT_MUST_ANSWER("t.status IN ('RETURNED', 'WAITING_FOR_CLIENT')"),
    TO_CLOSE("t.status = 'SOLVED'"),
    /** Solved and closed. A rejected ticket was never solved. */
    DONE("t.status = 'CLOSED' AND t.solvedAt IS NOT NULL"),
    /** The Root User. */
    REPORTER_MUST_ANSWER("t.status = 'IN_REVIEW' AND EXISTS (SELECT 1 FROM TicketInfoRequest q WHERE q.ticket.id = t.id AND q.kind = 'REPORTER' AND q.answeredAt IS NULL)"),
    TO_TRY("t.status = 'SOLVED' AND t.reporterFeedback IS NULL"),
    /** The Internal Solver. */
    MY_TASKS("t.internalSolver.id IN :acting AND t.route = 'INTERNAL' AND t.status IN ('WITH_INTERNAL_SOLVER', 'ON_HOLD')"),
    DUE_TODAY("t.dueAt >= :dayStart AND t.dueAt < :dayEnd AND t.status NOT IN ('SOLVED', 'CLOSED')"),
    /** The Analyzer. */
    TO_ROUTE("t.status = 'WITH_DATASOFT' AND t.pm.id IS NULL AND NOT EXISTS (SELECT 1 FROM TicketDispute d WHERE d.ticket.id = t.id AND d.stage <> 'RESOLVED')"),
    WAITING_FOR_CLIENT("t.status = 'WAITING_FOR_CLIENT'"),
    RETURNED("t.status = 'RETURNED'"),
    DISPUTED("EXISTS (SELECT 1 FROM TicketDispute d WHERE d.ticket.id = t.id AND d.stage <> 'RESOLVED')"),
    TO_DECIDE("EXISTS (SELECT 1 FROM TicketDispute d WHERE d.ticket.id = t.id AND d.stage = 'ADMIN_DECISION')"),
    /** The PM. A ticket where only an opinion was asked belongs to someone else. */
    TO_PLAN("t.pm.id IN :acting AND t.status = 'WITH_DATASOFT'"),
    TO_CHECK("t.pm.id IN :acting AND t.pmCheckPending = TRUE"),
    IN_WORK("t.pm.id IN :acting AND t.pmCheckPending = FALSE AND t.status IN ('PLANNED', 'IN_PROGRESS', 'ON_HOLD', 'WAITING_FOR_CLIENT')"),
    MY_LATE("t.pm.id IN :acting AND " + Late.CONDITION),
    GENERAL("t.route = 'DATASOFT_GENERAL' AND t.status NOT IN ('SOLVED', 'CLOSED')");

    /** Leaves out the old tickets at once: nobody has to do anything for them. A dispute can outlive its ticket (5.5). */
    static final String NOT_OVER = "(t.status <> 'CLOSED' OR t.id IN (SELECT o.ticket.id FROM TicketDispute o WHERE o.stage <> 'RESOLVED'))";

    /** While the clock is stopped, the time does not run. ticket.due_at is a copy of the active date (6.3), so only a few tickets need the second look. */
    static final class Late {

        static final String CONDITION = "(t.dueAt < :now AND "
                + "EXISTS (SELECT 1 FROM TicketDeadline l WHERE l.ticket.id = t.id AND l.state = 'ACTIVE' AND l.dueAt < COALESCE(l.pausedAt, :now)))";

        private Late() {
        }
    }

    private final String condition;

    TicketGroup(String condition) {
        this.condition = "(" + condition + ")";
    }

    /** The other groups never need the old tickets, so only this one looks at them. */
    boolean isOver() {
        return this == DONE;
    }

    String condition() {
        return condition;
    }
}
