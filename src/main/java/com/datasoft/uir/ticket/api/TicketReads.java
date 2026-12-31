package com.datasoft.uir.ticket.api;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.client.ClientAnalyzerRepository;
import com.datasoft.uir.client.ClientProductRepository;
import com.datasoft.uir.client.Coverage;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.deadline.TicketDeadline;
import com.datasoft.uir.deadline.TicketDeadlineRepository;
import com.datasoft.uir.file.AttachmentOwner;
import com.datasoft.uir.file.AttachmentRepository;
import com.datasoft.uir.file.FileService;
import com.datasoft.uir.team.Workload;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.access.TicketAccess;
import com.datasoft.uir.ticket.action.ActionRules;
import com.datasoft.uir.ticket.action.IntakeService;
import com.datasoft.uir.ticket.action.Texts;
import com.datasoft.uir.ticket.api.TicketController.BoardCard;
import com.datasoft.uir.ticket.api.TicketController.DatasoftPreview;
import com.datasoft.uir.ticket.api.TicketController.DeadlineChoice;
import com.datasoft.uir.ticket.api.TicketController.DeadlineSuggestion;
import com.datasoft.uir.ticket.api.TicketController.FilterClient;
import com.datasoft.uir.ticket.api.TicketController.FilterProduct;
import com.datasoft.uir.ticket.api.TicketController.HistoryLine;
import com.datasoft.uir.ticket.api.TicketController.MyWork;
import com.datasoft.uir.ticket.api.TicketController.NewTicketForm;
import com.datasoft.uir.ticket.api.TicketController.PersonChoice;
import com.datasoft.uir.ticket.api.TicketController.PmChoice;
import com.datasoft.uir.ticket.api.TicketController.ProductChoice;
import com.datasoft.uir.ticket.api.TicketController.RouteSuggestion;
import com.datasoft.uir.ticket.api.TicketController.SimilarTicket;
import com.datasoft.uir.ticket.api.TicketController.StepState;
import com.datasoft.uir.ticket.api.TicketController.TicketChoices;
import com.datasoft.uir.ticket.api.TicketController.TicketFilter;
import com.datasoft.uir.ticket.api.TicketController.TicketFilters;
import com.datasoft.uir.ticket.api.TicketController.TicketSort;
import com.datasoft.uir.ticket.api.TicketController.TrackingStep;
import com.datasoft.uir.ticket.api.TicketController.TrackingView;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketAssignment;
import com.datasoft.uir.ticket.domain.TicketEvent;
import com.datasoft.uir.ticket.domain.TicketEventRepository;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.ticket.domain.WorkStatus;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Parameter;
import jakarta.persistence.TypedQuery;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Everything that only reads tickets. One page is made of many queries. They must all see the same moment, or a change in between would mix old and new. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class TicketReads {

    private static final int SHOWN_UPDATES = 50;

    private final TicketAccess access;
    private final TicketViewMapper mapper;
    private final ActionRules rules;
    private final TicketDeadlineRepository deadlineRows;
    private final DeadlineService deadlines;
    private final TicketEventRepository events;
    private final ClientProductRepository products;
    private final AppUserRepository users;
    private final Coverage coverage;
    private final IntakeService intake;
    private final Workload workload;
    private final ClientAnalyzerRepository analyzers;
    private final AttachmentRepository files;
    private final Backups backups;
    private final SettingsService settings;
    private final EntityManager em;
    private final JdbcClient jdbc;
    private final Clock clock;

    TicketReads(TicketAccess access, TicketViewMapper mapper, ActionRules rules, TicketDeadlineRepository deadlineRows, DeadlineService deadlines,
            TicketEventRepository events, ClientProductRepository products, AppUserRepository users, Coverage coverage, IntakeService intake,
            Workload workload, ClientAnalyzerRepository analyzers, AttachmentRepository files, Backups backups, SettingsService settings, EntityManager em, JdbcClient jdbc, Clock clock) {
        this.access = access;
        this.mapper = mapper;
        this.rules = rules;
        this.deadlineRows = deadlineRows;
        this.deadlines = deadlines;
        this.events = events;
        this.products = products;
        this.users = users;
        this.coverage = coverage;
        this.intake = intake;
        this.workload = workload;
        this.analyzers = analyzers;
        this.files = files;
        this.backups = backups;
        this.settings = settings;
        this.em = em;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    TicketView ticket(CurrentUser me, String ticketNo) {
        Reader reader = access.reader(me);
        return mapper.view(access.find(reader, ticketNo), reader);
    }

    /** After an action. null when the person may not see the ticket any more, for example after sending it back. */
    TicketView afterAction(CurrentUser me, String ticketNo) {
        Reader reader = access.reader(me);
        return access.findIfVisible(reader, ticketNo).map(ticket -> mapper.view(ticket, reader)).orElse(null);
    }

    // ---- list (UC24)

    PageResponse<TicketRow> list(CurrentUser me, TicketFilter filter, TicketSort sort, boolean turned, PageQuery paging) {
        Reader reader = access.reader(me);
        if (filter.group() != null && !Dashboard.offers(me.role(), filter.group())) {
            throw new ApiException(ErrorCode.INVALID_INPUT, "This list is not for your role.");
        }
        StringBuilder where = new StringBuilder(" WHERE " + TicketAccess.where(reader));
        Map<String, Object> values = new HashMap<>();
        if (filter.q() != null && !filter.q().isBlank()) {
            where.append(" AND (t.ticketNo LIKE :text ESCAPE '!' OR t.title LIKE :text ESCAPE '!')");
            values.put("text", "%" + filter.q().strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
        }
        if (filter.status() != null && !filter.status().isEmpty()) {
            where.append(" AND t.status IN :status");
            values.put("status", filter.status());
        }
        if (filter.priority() != null && !filter.priority().isEmpty()) {
            where.append(" AND COALESCE(t.priority, t.reportedUrgency) IN :priority");
            values.put("priority", filter.priority());
        }
        if (filter.productId() != null) {
            where.append(" AND t.clientProduct.id = :product");
            values.put("product", filter.productId());
        }
        if (filter.clientId() != null) {
            where.append(" AND t.client.id = :client");
            values.put("client", filter.clientId());
        }
        if (filter.from() != null) {
            where.append(" AND t.submittedAt >= :from");
            values.put("from", filter.from().atStartOfDay(settings.zone()).toInstant());
        }
        if (filter.to() != null) {
            where.append(" AND t.submittedAt < :to");
            values.put("to", filter.to().plusDays(1).atStartOfDay(settings.zone()).toInstant());
        }
        if (filter.late() != null) {
            where.append(filter.late() ? " AND " : " AND NOT ").append(condition(TicketGroup.LATE, reader));
        }
        if (filter.general() != null) {
            where.append(filter.general() ? " AND t.route = 'DATASOFT_GENERAL'" : " AND t.route <> 'DATASOFT_GENERAL'");
        }
        if (filter.group() != null) {
            where.append(" AND ").append(condition(filter.group(), reader));
        }
        List<Ticket> page = tickets(reader, where + order(sort, turned, reader), values, paging.page() * paging.size(), paging.size());
        TypedQuery<Long> count = em.createQuery("SELECT COUNT(t) FROM Ticket t" + where, Long.class);
        fill(count, reader, values);
        return new PageResponse<>(rows(page, reader, clock.instant()), paging.page(), paging.size(), count.getSingleResult());
    }

    /** First only the numbers: sorting whole tickets with their long texts would take too long. */
    private List<Ticket> tickets(Reader reader, String whereAndOrder, Map<String, Object> values, int first, int most) {
        TypedQuery<Long> found = em.createQuery("SELECT t.id FROM Ticket t" + whereAndOrder, Long.class);
        fill(found, reader, values);
        List<Long> ids = found.setFirstResult(first).setMaxResults(most).getResultList();
        if (ids.isEmpty()) {
            return List.of();
        }
        TypedQuery<Ticket> query = em.createQuery("SELECT t FROM Ticket t JOIN FETCH t.client JOIN FETCH t.clientProduct JOIN FETCH t.reporter "
                + "JOIN FETCH t.supervisor LEFT JOIN FETCH t.internalSolver LEFT JOIN FETCH t.analyzer LEFT JOIN FETCH t.pm LEFT JOIN FETCH t.generalAdmin WHERE t.id IN :ids", Ticket.class);
        Map<Long, Ticket> tickets = query.setParameter("ids", ids).getResultList().stream().collect(Collectors.toMap(Ticket::getId, Function.identity()));
        return ids.stream().map(tickets::get).toList();
    }

    /** Gives every parameter of the text its value. */
    private void fill(TypedQuery<?> query, Reader reader, Map<String, Object> values) {
        values.forEach(query::setParameter);
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, settings.zone());
        Map<String, Object> known = Map.of("acting", reader.actingIds(), "myClient", reader.me().clientId() == null ? 0L : reader.me().clientId(), "now", now,
                "dayStart", today.atStartOfDay(settings.zone()).toInstant(), "dayEnd", today.plusDays(1).atStartOfDay(settings.zone()).toInstant());
        query.getParameters().stream().map(Parameter::getName).filter(known::containsKey).forEach(name -> query.setParameter(name, known.get(name)));
    }

    /** The numbers of a dashboard, all with one look at the tickets. */
    Map<TicketGroup, Long> count(Reader reader, List<TicketGroup> groups) {
        Map<TicketGroup, Long> found = new EnumMap<>(TicketGroup.class);
        // Closed tickets grow every day. They are counted alone, so the other numbers stay fast.
        groups.stream().filter(TicketGroup::isOver).forEach(group -> {
            TypedQuery<Long> over = em.createQuery("SELECT COUNT(t) FROM Ticket t WHERE " + TicketAccess.where(reader) + " AND " + condition(group, reader), Long.class);
            fill(over, reader, Map.of());
            found.put(group, over.getSingleResult());
        });
        List<TicketGroup> open = groups.stream().filter(group -> !group.isOver()).toList();
        if (open.isEmpty()) {
            return found;
        }
        String sums = open.stream().map(group -> "SUM(CASE WHEN " + condition(group, reader) + " THEN 1 ELSE 0 END)").collect(Collectors.joining(", "));
        TypedQuery<Object[]> query = em.createQuery("SELECT COUNT(t), " + sums + " FROM Ticket t WHERE " + TicketGroup.NOT_OVER + " AND " + TicketAccess.where(reader), Object[].class);
        fill(query, reader, Map.of());
        Object[] row = query.getSingleResult();
        for (int i = 0; i < open.size(); i++) {
            found.put(open.get(i), row[i + 1] == null ? 0 : ((Number) row[i + 1]).longValue());
        }
        return found;
    }

    List<TicketRow> first(Reader reader, TicketGroup group, int most) {
        String where = " WHERE " + (group.isOver() ? "" : TicketGroup.NOT_OVER + " AND ") + TicketAccess.where(reader) + " AND " + condition(group, reader);
        String order = group.isOver() ? " ORDER BY t.closedAt DESC, t.id DESC" : order(TicketSort.PRIORITY, false, reader);
        return rows(tickets(reader, where + order, Map.of(), 0, most), reader, clock.instant());
    }

    /** Products and companies that this person really has tickets of. Nobody learns the names of others. */
    TicketFilters filters(CurrentUser me) {
        Reader reader = access.reader(me);
        TypedQuery<Object[]> query = em.createQuery("SELECT p.id, p.name, c.id, c.name FROM ClientProduct p JOIN p.client c WHERE EXISTS (SELECT 1 FROM Ticket t WHERE t.clientProduct.id = p.id AND "
                + TicketAccess.where(reader) + ") ORDER BY c.name, p.name, p.id", Object[].class);
        fill(query, reader, Map.of());
        List<Object[]> rows = query.getResultList();
        Map<Long, String> clients = new LinkedHashMap<>();
        rows.forEach(row -> clients.put((Long) row[2], (String) row[3]));
        return new TicketFilters(rows.stream().map(row -> new FilterProduct((Long) row[0], (String) row[1], (Long) row[2])).toList(),
                clients.entrySet().stream().map(client -> new FilterClient(client.getKey(), client.getValue())).toList());
    }

    /** The deadline of work inside the client's office is not for Datasoft (4.4), also when the ticket was there before. */
    private static String condition(TicketGroup group, Reader reader) {
        return group == TicketGroup.LATE && ofDatasoft(reader) ? "(t.route <> 'INTERNAL' AND " + group.condition() + ")" : group.condition();
    }

    private static boolean ofDatasoft(Reader reader) {
        return !reader.ofClient() && !reader.isOverallAdmin();
    }

    /** Only these texts ever get into the query. turned: the other way round. */
    private static String order(TicketSort sort, boolean turned, Reader reader) {
        String priority = "CASE COALESCE(t.priority, t.reportedUrgency) WHEN 'CRITICAL' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'NORMAL' THEN 2 ELSE 3 END";
        // What is done comes last, or old closed tickets would hide the new ones.
        String open = "CASE t.status WHEN 'CLOSED' THEN 2 WHEN 'SOLVED' THEN 1 ELSE 0 END, ";
        // A hidden deadline must not show in the order either.
        String due = ofDatasoft(reader) ? "CASE WHEN t.route = 'INTERNAL' THEN NULL ELSE t.dueAt END" : "t.dueAt";
        String way = turned ? " DESC" : "";
        return " ORDER BY " + switch (sort == null ? TicketSort.NEWEST : sort) {
            case NEWEST -> "t.id DESC";
            case OLDEST -> "t.id";
            case DEADLINE -> open + "CASE WHEN " + due + " IS NULL THEN 1 ELSE 0 END, " + due + way + ", t.id";
            // Late tickets stay on top (UC20).
            case PRIORITY -> open + (turned ? "" : "CASE WHEN " + condition(TicketGroup.LATE, reader) + " THEN 0 ELSE 1 END, ") + priority + way + ", t.id";
            case UPDATED -> "t.updatedAt DESC, t.id DESC";
            case TITLE -> "t.title" + way + ", t.id";
            case CLIENT -> "t.client.name" + way + ", t.id";
            case STATUS -> "CASE t.status WHEN 'NEW' THEN 0 WHEN 'IN_REVIEW' THEN 1 WHEN 'WITH_INTERNAL_SOLVER' THEN 2 WHEN 'WITH_DATASOFT' THEN 3 WHEN 'RETURNED' THEN 4 WHEN 'PLANNED' THEN 5 "
                    + "WHEN 'IN_PROGRESS' THEN 6 WHEN 'ON_HOLD' THEN 7 WHEN 'WAITING_FOR_CLIENT' THEN 8 WHEN 'SOLVED' THEN 9 ELSE 10 END" + way + ", t.id";
        };
    }

    private List<TicketRow> rows(List<Ticket> tickets, Reader reader, Instant now) {
        List<Long> ids = tickets.stream().map(Ticket::getId).toList();
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, TicketDeadline> active = deadlineRows.active(ids).stream().collect(Collectors.toMap(row -> row.getTicket().getId(), Function.identity()));
        Set<Long> asked = new HashSet<>(em.createQuery("SELECT q.ticket.id FROM TicketInfoRequest q WHERE q.kind = 'REPORTER' AND q.answeredAt IS NULL AND q.ticket.id IN :ids",
                Long.class).setParameter("ids", ids).getResultList());
        Set<Long> adminsDecide = new HashSet<>(em.createQuery("SELECT d.ticket.id FROM TicketDispute d WHERE d.stage = 'ADMIN_DECISION' AND d.ticket.id IN :ids", Long.class)
                .setParameter("ids", ids).getResultList());
        return tickets.stream().map(ticket -> {
            boolean hidden = ofDatasoft(reader) && ticket.getRoute() == TicketRoute.INTERNAL;
            TicketDeadline deadline = hidden ? null : active.get(ticket.getId());
            return new TicketRow(ticket.getTicketNo(), ticket.getTitle(), ticket.getClientProduct().getName(), ticket.getClient().getName(), ticket.getStatus(),
                    ticket.getPriority() == null ? ticket.getReportedUrgency() : ticket.getPriority(), ticket.getPriority() != null, hidden ? null : ticket.getDueAt(),
                    deadline != null && deadline.getPausedAt() != null, deadline != null && DeadlineService.lateAt(deadline, now),
                    deadline != null && DeadlineService.nearAt(deadline, now), People.withNow(ticket, asked.contains(ticket.getId()), adminsDecide.contains(ticket.getId()), reader),
                    ticket.getSubmittedAt(), finishedAt(ticket), ticket.getUpdatedAt(), ticket.getVersion());
        }).toList();
    }

    private static Instant finishedAt(Ticket ticket) {
        return ticket.getStatus() == TicketStatus.CLOSED ? ticket.getClosedAt() : ticket.getStatus() == TicketStatus.SOLVED ? ticket.getSolvedAt() : null;
    }

    // ---- history and tracking

    private static List<Visibility> kinds(Ticket ticket, Reader reader) {
        return switch (reader.role()) {
            case ROOT_USER, CLIENT_SUPERVISOR, INTERNAL_SOLVER, CLIENT_ADMIN -> List.of(Visibility.CLIENT, Visibility.BOTH);
            case ISSUE_ANALYZER, DATASOFT_ADMIN, DEVELOPER -> List.of(Visibility.DATASOFT, Visibility.BOTH);
            case PROJECT_MANAGER -> reader.seesDevelopersOf(ticket) ? List.of(Visibility.DATASOFT, Visibility.PM_TEAM, Visibility.BOTH)
                    : List.of(Visibility.DATASOFT, Visibility.BOTH);
            case OVERALL_ADMIN -> List.of(Visibility.values());
        };
    }

    PageResponse<HistoryLine> history(CurrentUser me, String ticketNo, PageQuery paging) {
        Reader reader = access.reader(me);
        return history(access.find(reader, ticketNo), reader, PageRequest.of(paging.page(), paging.size()));
    }

    private PageResponse<HistoryLine> history(Ticket ticket, Reader reader, PageRequest paging) {
        return PageResponse.of(events.ofTicket(ticket.getId(), kinds(ticket, reader), paging), event -> new HistoryLine(event.getCreatedAt(),
                People.actor(event.getActor(), event.getActorRole(), ticket, reader), Texts.read(event, reader), from(event, reader), event.getToStatus()));
    }

    /** Datasoft must not learn how far the client was before the ticket came (4.4). */
    private static TicketStatus from(TicketEvent event, Reader reader) {
        boolean arrives = event.getAction() == TicketAction.SEND_TO_DATASOFT || event.getAction() == TicketAction.ADMIN_SET_STATUS;
        return ofDatasoft(reader) && arrives ? null : event.getFromStatus();
    }

    TrackingView tracking(CurrentUser me, String ticketNo) {
        Reader reader = access.reader(me);
        Ticket ticket = access.find(reader, ticketNo);
        TicketRow row = rows(List.of(ticket), reader, clock.instant()).getFirst();
        return new TrackingView(row.ticketNo(), row.title(), row.status(), row.withNow(), row.dueAt(), row.clockStopped(), row.late(), row.nearDeadline(),
                steps(ticket, reader), history(ticket, reader, PageRequest.of(0, SHOWN_UPDATES)).items());
    }

    /** The progress line (5.8). The newest step that is done is the one of now. */
    static List<TrackingStep> steps(Ticket ticket, Reader reader) {
        TicketStatus status = ticket.getStatus();
        boolean closed = status == TicketStatus.CLOSED;
        // After a return, the client has it again, so this step is open again.
        boolean sent = ticket.getSentToDatasoftAt() != null && (ticket.getRoute() != TicketRoute.INTERNAL || closed);
        // Datasoft does not see the work inside the office of the client (4.4).
        Instant insideSince = reader.ofClient() || reader.isOverallAdmin() ? ticket.getInternalStartedAt() : null;
        boolean paused = status == TicketStatus.ON_HOLD || status == TicketStatus.WAITING_FOR_CLIENT
                && (ticket.getStatusBeforeWait() == TicketStatus.IN_PROGRESS || ticket.getStatusBeforeWait() == TicketStatus.ON_HOLD);
        // A pause does not take the step back.
        boolean working = insideSince != null || status == TicketStatus.IN_PROGRESS || paused && ticket.getRoute() != TicketRoute.INTERNAL || ticket.getSolvedAt() != null;
        boolean solved = ticket.getSolvedAt() != null && (closed || status == TicketStatus.SOLVED);
        record Step(String label, boolean done, Instant at) {
        }
        List<Step> steps = new ArrayList<>();
        steps.add(new Step("Submitted", true, ticket.getSubmittedAt()));
        steps.add(new Step("Reviewed", ticket.getReviewedAt() != null, ticket.getReviewedAt()));
        if (sent || status == TicketStatus.NEW || status == TicketStatus.IN_REVIEW || status == TicketStatus.RETURNED) {
            steps.add(new Step("With Datasoft", sent, ticket.getSentToDatasoftAt()));
        }
        steps.add(new Step("In Progress", working, insideSince));
        steps.add(new Step("Solved", solved, solved ? ticket.getSolvedAt() : null));
        steps.add(new Step("Closed", closed, ticket.getClosedAt()));
        if (closed) {
            // A rejected ticket never was in progress.
            steps.removeIf(step -> !step.done());
        }
        int now = 0;
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).done()) {
                now = i;
            }
        }
        List<TrackingStep> shown = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            StepState state = i == now ? StepState.NOW : i < now ? StepState.DONE : StepState.TODO;
            shown.add(new TrackingStep(step.label(), state, step.at()));
        }
        return shown;
    }

    // ---- what the forms need

    /** Only for people who can choose. The lists of others stay empty. */
    TicketChoices choices(CurrentUser me, String ticketNo) {
        Reader reader = access.reader(me);
        Ticket ticket = access.find(reader, ticketNo);
        List<TicketAction> actions = rules.available(reader, ticket);
        long clientId = ticket.getClient().getId();
        boolean plans = actions.contains(TicketAction.PLAN) || actions.contains(TicketAction.ASSIGN_SOLVER) || actions.contains(TicketAction.SOLVE_MYSELF);
        AppUser supervisor = ticket.getSupervisor();
        boolean onLeave = actions.contains(TicketAction.REASSIGN_SUPERVISOR) && users.isOnLeave(supervisor.getId(), backups.today());
        return new TicketChoices(
                actions.contains(TicketAction.ASSIGN_SOLVER) ? solvers(clientId) : List.of(),
                actions.contains(TicketAction.REASSIGN_SUPERVISOR) ? supervisors(clientId, supervisor) : List.of(), onLeave,
                plans ? deadlineChoices() : List.of(),
                actions.contains(TicketAction.SEND_TO_DATASOFT) ? products(clientId) : List.of(), pms(ticket, actions),
                actions.contains(TicketAction.ROUTE_TO_GENERAL) ? users.others(0, Role.DATASOFT_ADMIN, null, UserStatus.ACTIVE).stream()
                        .map(user -> new PersonChoice(user.getId(), user.getFullName(), 0, false)).toList() : List.of(),
                actions.contains(TicketAction.PLAN) || actions.contains(TicketAction.CHANGE_ASSIGNEES)
                        ? workload.forTicket(ticket.getTeam() == null ? null : ticket.getTeam().getId(), ticket.getId()) : List.of(),
                actions.contains(TicketAction.REASSIGN_ANALYZER) ? others(analyzers.active(clientId), ticket.getAnalyzer()) : List.of(),
                actions.contains(TicketAction.REASSIGN_PM) ? newPms(ticket) : List.of(),
                actions.contains(TicketAction.REOPEN) ? rules.reopenDaysLeft(ticket).orElse(null) : null);
    }

    private static List<PersonChoice> others(List<AppUser> all, AppUser now) {
        return all.stream().filter(user -> !user.getId().equals(now.getId())).map(user -> new PersonChoice(user.getId(), user.getFullName(), 0, false)).toList();
    }

    private List<PersonChoice> newPms(Ticket ticket) {
        Map<Long, PersonChoice> all = new LinkedHashMap<>();
        coverage.teams(ticket.getClient().getId(), ticket.getClientProduct().getId()).stream().filter(team -> team.pmId() != ticket.getPm().getId())
                .forEach(team -> all.putIfAbsent(team.pmId(), new PersonChoice(team.pmId(), team.pmName(), 0, false)));
        return List.copyOf(all.values());
    }

    DeadlineSuggestion deadlineSuggestion(CurrentUser me, String ticketNo, Priority priority) {
        access.find(access.reader(me), ticketNo);
        return new DeadlineSuggestion(priority, deadlines.suggest(priority, clock.instant()).orElse(null));
    }

    // ---- the board of a developer (UC15)

    MyWork myWork(CurrentUser me, PageQuery paging) {
        if (me.role() != Role.DEVELOPER) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Only developers have a board.");
        }
        Reader reader = access.reader(me);
        String withTicket = " FROM TicketAssignment w JOIN FETCH w.developer JOIN FETCH w.ticket t JOIN FETCH t.client JOIN FETCH t.clientProduct LEFT JOIN FETCH t.pm";
        String mine = " WHERE w.developer.id IN :acting AND w.endedAt IS NULL AND ";
        List<TicketAssignment> open = em.createQuery("SELECT w" + withTicket + mine + "w.workStatus <> 'DONE' ORDER BY CASE WHEN t.dueAt IS NULL THEN 1 ELSE 0 END, t.dueAt, t.id",
                TicketAssignment.class).setParameter("acting", reader.actingIds()).getResultList();
        // First only the numbers, as in tickets(): this part grows for ever.
        List<Long> doneIds = em.createQuery("SELECT w.id FROM TicketAssignment w JOIN w.ticket t" + mine + "w.workStatus = 'DONE' ORDER BY t.updatedAt DESC, t.id DESC", Long.class)
                .setParameter("acting", reader.actingIds()).setFirstResult(paging.page() * paging.size()).setMaxResults(paging.size()).getResultList();
        List<TicketAssignment> done = doneIds.isEmpty() ? List.of() : em.createQuery("SELECT w" + withTicket + " WHERE w.id IN :ids ORDER BY t.updatedAt DESC, t.id DESC", TicketAssignment.class)
                .setParameter("ids", doneIds).getResultList();
        long count = em.createQuery("SELECT COUNT(w) FROM TicketAssignment w JOIN w.ticket t" + mine + "w.workStatus = 'DONE'", Long.class).setParameter("acting", reader.actingIds()).getSingleResult();
        return new MyWork(cards(open.stream().filter(work -> work.getWorkStatus() == WorkStatus.TODO).toList(), reader),
                cards(open.stream().filter(work -> work.getWorkStatus() != WorkStatus.TODO).toList(), reader),
                new PageResponse<>(cards(done, reader), paging.page(), paging.size(), count));
    }

    private List<BoardCard> cards(List<TicketAssignment> works, Reader reader) {
        List<TicketRow> rows = rows(works.stream().map(TicketAssignment::getTicket).toList(), reader, clock.instant());
        List<BoardCard> cards = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            cards.add(new BoardCard(rows.get(i), works.get(i).getPendingReasonCode(), !works.get(i).getDeveloper().getId().equals(reader.me().id())));
        }
        return cards;
    }

    private List<ProductChoice> products(long clientId) {
        return products.ofClient(clientId).stream().filter(row -> row.isActive()).map(row -> new ProductChoice(row.getId(), row.getName(), row.getProduct() != null)).toList();
    }

    /** For routing: PMs who lead a team of this client. For an opinion: every active PM. The suggested one is first. */
    private List<PmChoice> pms(Ticket ticket, List<TicketAction> actions) {
        List<PmChoice> leads = coverage.teams(ticket.getClient().getId(), ticket.getClientProduct().getId()).stream()
                .map(team -> new PmChoice(team.pmId(), team.pmName(), team.teamId(), team.teamName(), team.coversProduct())).toList();
        if (actions.contains(TicketAction.ROUTE_TO_PM)) {
            return leads;
        }
        if (!actions.contains(TicketAction.DISPUTE_ASK_PM)) {
            return List.of();
        }
        Map<Long, PmChoice> all = new LinkedHashMap<>();
        leads.forEach(pm -> all.putIfAbsent(pm.id(), pm));
        users.others(0, Role.PROJECT_MANAGER, null, UserStatus.ACTIVE).forEach(user -> all.putIfAbsent(user.getId(), new PmChoice(user.getId(), user.getFullName(), null, null, false)));
        return List.copyOf(all.values());
    }

    /** Exactly what Datasoft gets (UC10). Without productId: the product of the ticket. */
    DatasoftPreview datasoftPreview(CurrentUser me, String ticketNo, Long productId) {
        Reader reader = access.reader(me);
        Ticket ticket = access.find(reader, ticketNo);
        if (!rules.available(reader, ticket).contains(TicketAction.SEND_TO_DATASOFT)) {
            throw new ApiException(ErrorCode.ACTION_NOT_ALLOWED, "This ticket cannot be sent to Datasoft now.");
        }
        long chosen = productId == null ? ticket.getClientProduct().getId() : productId;
        ApiException problem = intake.whyNot(ticket, chosen);
        // A product that is turned off is a problem too, but the window must open, so another one can be chosen.
        String product = products.findById(chosen).filter(row -> row.getClient().getId().equals(ticket.getClient().getId()))
                .orElse(ticket.getClientProduct()).getName();
        return new DatasoftPreview(ticket.getTicketNo(), ticket.getTitle(), ticket.getDescription(), product, ticket.getClient().getName(),
                ticket.getReporter().getFullName(), ticket.getReportedUrgency(), ticket.getIssueStartedAt(),
                TicketViewMapper.linkedForDatasoft(ticket), files.ofTicket(ticket.getId(), List.of(AttachmentOwner.TICKET)).stream().map(FileService::view).toList(), problem == null,
                problem == null ? null : problem.code(), problem == null ? List.of() : List.of(problem.getMessage()));
    }

    RouteSuggestion routeSuggestion(CurrentUser me, String ticketNo) {
        Reader reader = access.reader(me);
        Ticket ticket = access.find(reader, ticketNo);
        // Only for the person who chooses a PM. The client never sees this name (4.4).
        List<TicketAction> actions = rules.available(reader, ticket);
        if (!actions.contains(TicketAction.ROUTE_TO_PM) && !actions.contains(TicketAction.DISPUTE_ASK_PM)) {
            throw new ApiException(ErrorCode.ACTION_NOT_ALLOWED, "This ticket does not need a PM now.");
        }
        return coverage.suggested(ticket.getClient().getId(), ticket.getClientProduct().getId())
                .map(team -> new RouteSuggestion(team.teamId(), team.teamName(), team.pmId(), team.pmName())).orElse(new RouteSuggestion(null, null, null, null));
    }

    private List<PersonChoice> solvers(long clientId) {
        Map<Long, Integer> open = new HashMap<>();
        jdbc.sql("SELECT internal_solver_id, COUNT(*) FROM ticket WHERE client_id = ? AND status IN ('WITH_INTERNAL_SOLVER', 'ON_HOLD') AND route = 'INTERNAL' "
                + "AND internal_solver_id IS NOT NULL GROUP BY internal_solver_id").param(clientId).query(row -> {
                    open.put(row.getLong(1), row.getInt(2));
                });
        return users.others(0, Role.INTERNAL_SOLVER, clientId, UserStatus.ACTIVE).stream()
                .map(user -> new PersonChoice(user.getId(), user.getFullName(), open.getOrDefault(user.getId(), 0), false)).toList();
    }

    private List<PersonChoice> supervisors(long clientId, AppUser now) {
        Long backup = now.getBackupUser() == null ? null : now.getBackupUser().getId();
        return users.others(now.getId(), Role.CLIENT_SUPERVISOR, clientId, UserStatus.ACTIVE).stream()
                .map(user -> new PersonChoice(user.getId(), user.getFullName(), 0, user.getId().equals(backup))).toList();
    }

    private List<DeadlineChoice> deadlineChoices() {
        Instant now = clock.instant();
        return Arrays.stream(Priority.values()).map(priority -> new DeadlineChoice(priority, deadlines.within(priority), deadlines.suggest(priority, now).orElse(null)))
                .toList();
    }

    NewTicketForm newTicketForm(CurrentUser me) {
        if (me.role() != Role.ROOT_USER) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Only a Root User can report a problem.");
        }
        AppUser user = users.findById(me.id()).orElseThrow();
        return new NewTicketForm(products.ofClient(me.clientId()).stream().filter(row -> row.isActive())
                .map(row -> new ProductChoice(row.getId(), row.getName(), row.getProduct() != null)).toList(), user.getSupervisor() == null ? null : user.getSupervisor().getFullName());
    }

    /** Similar open tickets of the own company (7.8). Titles of others are shown, but never who wrote them. */
    List<SimilarTicket> similar(CurrentUser me, Long productId, String text) {
        // Only for the form of the Root User. Others may see only their own tickets (4.3).
        if (me.role() != Role.ROOT_USER) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Only a Root User can report a problem.");
        }
        if (text.isBlank()) {
            return List.of();
        }
        Set<Long> acting = access.reader(me).actingIds();
        String words = text.strip().substring(0, Math.min(text.strip().length(), 500));
        return jdbc.sql("""
                SELECT ticket_no, title, status, COALESCE(priority, reported_urgency) AS priority, submitted_at, reporter_id
                FROM ticket
                WHERE client_id = :client AND status <> 'CLOSED' AND MATCH(title, description) AGAINST (:text IN NATURAL LANGUAGE MODE)
                ORDER BY client_product_id = :product DESC, MATCH(title, description) AGAINST (:text IN NATURAL LANGUAGE MODE) DESC LIMIT 5""")
                .param("client", me.clientId()).param("text", words).param("product", productId)
                .query((row, number) -> new SimilarTicket(row.getString("ticket_no"), row.getString("title"), TicketStatus.valueOf(row.getString("status")),
                        Priority.valueOf(row.getString("priority")), row.getObject("submitted_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                        acting.contains(row.getLong("reporter_id")))).list();
    }
}
