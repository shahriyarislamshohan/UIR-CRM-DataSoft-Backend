package com.datasoft.uir.ticket.api;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.chat.ChatService;
import com.datasoft.uir.client.Readiness;
import com.datasoft.uir.team.Workload;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.access.TicketAccess;
import com.datasoft.uir.ticket.api.DashboardController.DashboardCard;
import com.datasoft.uir.ticket.api.DashboardController.DashboardSection;
import com.datasoft.uir.ticket.api.DashboardController.DashboardView;
import com.datasoft.uir.ticket.api.DashboardController.WorkRow;
import com.datasoft.uir.ticket.domain.WorkStatus;
import com.datasoft.uir.user.Role;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** The first page of every role: a few numbers and short lists (section 12). */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class Dashboard {

    private static final int MOST = 6;
    private static final int WORK = 20;

    /** A number of tickets. */
    private record Card(TicketGroup group, String label, String hint, boolean alert) {
    }

    private record Section(TicketGroup group, String title) {
    }

    private final TicketAccess access;
    private final TicketReads reads;
    private final Workload workload;
    private final ChatService chats;
    private final Readiness readiness;
    private final JdbcClient jdbc;

    Dashboard(TicketAccess access, TicketReads reads, Workload workload, ChatService chats, Readiness readiness, JdbcClient jdbc) {
        this.access = access;
        this.reads = reads;
        this.workload = workload;
        this.chats = chats;
        this.readiness = readiness;
        this.jdbc = jdbc;
    }

    private static List<Card> cards(Role role) {
        Card late = new Card(TicketGroup.LATE, "Late", "Past the deadline", true);
        Card disputes = new Card(TicketGroup.TO_DECIDE, "Disputes", "Need a decision", true);
        return switch (role) {
            case ROOT_USER -> List.of(new Card(TicketGroup.OPEN, "Open", "Not closed yet", false),
                    new Card(TicketGroup.REPORTER_MUST_ANSWER, "Waiting for my answer", "Your supervisor asks", false),
                    new Card(TicketGroup.TO_TRY, "To try", "Solved, please check", false));
            case CLIENT_SUPERVISOR -> List.of(new Card(TicketGroup.TO_REVIEW, "New to check", "Most urgent first", false),
                    new Card(TicketGroup.INSIDE, "Inside", "With our own team", false), new Card(TicketGroup.AT_DATASOFT, "With Datasoft", "Datasoft team", false),
                    new Card(TicketGroup.CLIENT_MUST_ANSWER, "Waiting for me", "Datasoft needs an answer", false), late,
                    new Card(TicketGroup.TO_CLOSE, "To close", "Solved, please confirm", false), new Card(TicketGroup.DONE, "Solved", "Finished and closed", false));
            case INTERNAL_SOLVER -> List.of(new Card(TicketGroup.MY_TASKS, "My tasks", "Open now", false), new Card(TicketGroup.DUE_TODAY, "Due today", "Until midnight", false), late);
            case CLIENT_ADMIN -> List.of(new Card(TicketGroup.OPEN, "Open tickets", "All of the company", false), disputes, late);
            case ISSUE_ANALYZER -> List.of(new Card(TicketGroup.TO_ROUTE, "New tickets", "From all clients", false),
                    new Card(TicketGroup.WAITING_FOR_CLIENT, "Waiting for client", "The clock is stopped", false), new Card(TicketGroup.RETURNED, "Returned", "The client decides", false),
                    new Card(TicketGroup.DISPUTED, "Disputes", "Not agreed yet", false));
            case PROJECT_MANAGER -> List.of(new Card(TicketGroup.TO_PLAN, "Unassigned", "Need a plan", false), new Card(TicketGroup.TO_CHECK, "To check", "The work is done", false),
                    new Card(TicketGroup.IN_WORK, "In progress", "With developers", false), new Card(TicketGroup.MY_LATE, "Late", "Write the reason", true));
            // The board has the numbers.
            case DEVELOPER -> List.of();
            case DATASOFT_ADMIN -> List.of(new Card(TicketGroup.GENERAL, "General requests", "No coding needed", false), late, disputes);
            case OVERALL_ADMIN -> List.of(new Card(TicketGroup.OPEN, "Open tickets", "All companies", false), late, disputes);
        };
    }

    private static List<Section> sections(Role role) {
        return switch (role) {
            case ROOT_USER -> List.of(new Section(TicketGroup.TO_TRY, "Please check the fix"), new Section(TicketGroup.REPORTER_MUST_ANSWER, "Your supervisor needs details"));
            case CLIENT_SUPERVISOR -> List.of(new Section(TicketGroup.TO_REVIEW, "Check these first"), new Section(TicketGroup.TO_CLOSE, "Waiting to be closed"),
                    new Section(TicketGroup.CLIENT_MUST_ANSWER, "Datasoft needs your answer"), new Section(TicketGroup.INSIDE, "Inside our office"),
                    new Section(TicketGroup.AT_DATASOFT, "With Datasoft"), new Section(TicketGroup.DONE, "Solved and closed, newest first"));
            case INTERNAL_SOLVER -> List.of(new Section(TicketGroup.MY_TASKS, "My tasks"));
            case CLIENT_ADMIN -> List.of(new Section(TicketGroup.TO_DECIDE, "Disputes: your decision is needed"), new Section(TicketGroup.NOT_CHECKED, "Not checked in time"),
                    new Section(TicketGroup.OPEN, "Open tickets"));
            case ISSUE_ANALYZER -> List.of(new Section(TicketGroup.TO_ROUTE, "New from clients"), new Section(TicketGroup.CLIENT_MUST_ANSWER, "Waiting for the client or returned"),
                    new Section(TicketGroup.DISPUTED, "Disputes"), new Section(TicketGroup.OPEN, "All open tickets"));
            case PROJECT_MANAGER -> List.of(new Section(TicketGroup.MY_LATE, "Late: write the reason and a new date"), new Section(TicketGroup.TO_PLAN, "Unassigned"),
                    new Section(TicketGroup.TO_CHECK, "Check the fix"));
            case DEVELOPER -> List.of();
            case DATASOFT_ADMIN -> List.of(new Section(TicketGroup.GENERAL, "General Requests"), new Section(TicketGroup.TO_DECIDE, "Disputes: your decision is needed"),
                    new Section(TicketGroup.LATE, "Late tickets"));
            case OVERALL_ADMIN -> List.of(new Section(TicketGroup.LATE, "Late tickets"), new Section(TicketGroup.TO_DECIDE, "Disputes"));
        };
    }

    /** Some groups tell what a view hides, for example a question inside the client's office. So a list opens only the groups of the own dashboard. */
    static boolean offers(Role role, TicketGroup group) {
        return cards(role).stream().anyMatch(card -> card.group() == group) || sections(role).stream().anyMatch(section -> section.group() == group);
    }

    DashboardView of(CurrentUser me) {
        Reader reader = access.reader(me);
        List<Card> cards = cards(me.role());
        List<Section> sections = sections(me.role());
        List<TicketGroup> groups = new ArrayList<>(cards.stream().map(Card::group).toList());
        sections.stream().map(Section::group).filter(group -> !groups.contains(group)).forEach(groups::add);
        Map<TicketGroup, Long> numbers = reads.count(reader, groups);

        List<DashboardCard> shown = new ArrayList<>(cards.stream()
                .map(card -> new DashboardCard(card.group().name(), card.label(), numbers.get(card.group()), card.hint(), "group=" + card.group(), card.alert() && numbers.get(card.group()) > 0))
                .toList());
        shown.addAll(others(reader));
        // An empty list needs no query.
        List<DashboardSection> lists = sections.stream().map(section -> new DashboardSection(section.group().name(), section.title(), "group=" + section.group(), numbers.get(section.group()),
                numbers.get(section.group()) == 0 ? List.of() : reads.first(reader, section.group(), MOST))).toList();
        boolean leads = me.role() == Role.PROJECT_MANAGER;
        return new DashboardView(shown, lists, leads ? work(reader) : List.of(), leads ? workload.ofPm(reader.actingIds()) : List.of());
    }

    private List<WorkRow> work(Reader reader) {
        List<TicketRow> tickets = reads.first(reader, TicketGroup.IN_WORK, WORK);
        if (tickets.isEmpty()) {
            return List.of();
        }
        Map<String, List<String>> names = new LinkedHashMap<>();
        // With more than one developer, the ticket can be in progress while one of them waits.
        Map<String, List<String>> waiting = new LinkedHashMap<>();
        // The group has only tickets of this PM, so the names are for them (4.2, rule 3).
        jdbc.sql("""
                SELECT t.ticket_no, u.full_name, a.work_status FROM ticket_assignment a JOIN ticket t ON t.id = a.ticket_id JOIN app_user u ON u.id = a.developer_id
                WHERE a.ended_at IS NULL AND t.ticket_no IN (:numbers) ORDER BY a.id""").param("numbers", tickets.stream().map(TicketRow::ticketNo).toList())
                .query(row -> {
                    names.computeIfAbsent(row.getString(1), number -> new ArrayList<>()).add(row.getString(2));
                    if (row.getString(3).equals(WorkStatus.PENDING.name())) {
                        waiting.computeIfAbsent(row.getString(1), number -> new ArrayList<>()).add(row.getString(2));
                    }
                });
        return tickets.stream().map(ticket -> new WorkRow(ticket, names.getOrDefault(ticket.ticketNo(), List.of()), waiting.getOrDefault(ticket.ticketNo(), List.of()))).toList();
    }

    /** Numbers that are not about tickets. */
    private List<DashboardCard> others(Reader reader) {
        return switch (reader.role()) {
            case CLIENT_ADMIN -> List.of(users("Company users", reader.me().clientId()));
            case ISSUE_ANALYZER -> List.of(new DashboardCard("UNREAD_CHATS", "Unread chats", chats.unreadChats(reader), "From clients and PMs", null, false));
            case DATASOFT_ADMIN -> {
                long all = number("SELECT COUNT(*) FROM project_team WHERE active");
                long withoutPm = number("SELECT COUNT(*) FROM project_team t LEFT JOIN app_user u ON u.id = t.pm_id WHERE t.active AND (u.id IS NULL OR u.status <> 'ACTIVE')");
                yield List.of(users("Users", 0L), new DashboardCard("TEAMS", "Teams", all, withoutPm == 0 ? "All have a PM" : withoutPm + " without a PM", null, withoutPm > 0));
            }
            case OVERALL_ADMIN -> {
                List<Long> clients = jdbc.sql("SELECT id FROM client WHERE active").query(Long.class).list();
                long notReady = clients.isEmpty() ? 0 : readiness.missing(clients).values().stream().filter(missing -> !missing.isEmpty()).count();
                long failed = number("SELECT COUNT(*) FROM outbound_message WHERE state = 'FAILED'");
                yield List.of(new DashboardCard("CLIENTS", "Clients", clients.size(), notReady == 0 ? "All are ready" : notReady + " not ready", null, notReady > 0), users("Users", null),
                        new DashboardCard("FAILED_EMAILS", "Failed emails", failed, "Could not be sent", null, failed > 0));
            }
            default -> List.of();
        };
    }

    /** clientId: a company, 0 for Datasoft, or null for everyone. */
    private DashboardCard users(String label, Long clientId) {
        String who = clientId == null ? "" : clientId == 0 ? " AND client_id IS NULL AND role <> 'OVERALL_ADMIN'" : " AND client_id = " + clientId;
        long active = number("SELECT COUNT(*) FROM app_user WHERE status = 'ACTIVE'" + who);
        long invited = number("SELECT COUNT(*) FROM app_user WHERE status = 'INVITED'" + who);
        return new DashboardCard("USERS", label, active, invited + " invited", null, false);
    }

    private long number(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }
}
