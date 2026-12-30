package com.datasoft.uir.team;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.client.Client;
import com.datasoft.uir.client.ClientAdmin;
import com.datasoft.uir.client.ClientAnalyzerRepository;
import com.datasoft.uir.client.ClientProduct;
import com.datasoft.uir.client.ClientProductRepository;
import com.datasoft.uir.client.ClientRepository;
import com.datasoft.uir.common.audit.AuditLogService;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.team.TeamController.TeamPerson;
import com.datasoft.uir.team.TeamController.TeamProductView;
import com.datasoft.uir.team.TeamController.TeamRequest;
import com.datasoft.uir.team.TeamController.TeamView;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import com.datasoft.uir.user.Workplaces;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Project teams (UC5): a client, a PM, developers and the products they cover. */
@Service
@Transactional
public class TeamAdmin {

    private final ProjectTeamRepository teams;
    private final ClientRepository clients;
    private final ClientProductRepository products;
    private final ClientAnalyzerRepository analyzers;
    private final ClientAdmin clientAdmin;
    private final AppUserRepository users;
    private final Workplaces workplaces;
    private final AuditLogService audit;
    private final JdbcClient jdbc;
    private final EntityManager em;

    public TeamAdmin(ProjectTeamRepository teams, ClientRepository clients, ClientProductRepository products, ClientAnalyzerRepository analyzers,
            ClientAdmin clientAdmin, AppUserRepository users, Workplaces workplaces, AuditLogService audit, JdbcClient jdbc,
            EntityManager em) {
        this.teams = teams;
        this.clients = clients;
        this.products = products;
        this.analyzers = analyzers;
        this.clientAdmin = clientAdmin;
        this.users = users;
        this.workplaces = workplaces;
        this.audit = audit;
        this.jdbc = jdbc;
        this.em = em;
    }

    @Transactional(readOnly = true)
    public PageResponse<TeamView> list(Long clientId, PageQuery paging) {
        return PageResponse.of(teams.search(clientId, paging.toPageable(Sort.by("name", "id"))), this::view);
    }

    @Transactional(readOnly = true)
    public TeamView get(long id) {
        return view(teams.findById(id).orElseThrow(TeamAdmin::notFound));
    }

    public TeamView add(CurrentUser me, TeamRequest request) {
        ProjectTeam team = new ProjectTeam();
        team.setClient(clients.lockById(request.clientId()).orElseThrow(() -> broken("Please choose a client.")));
        fill(me, team, request);
        audit.record(me, request.clientId(), "TEAM_ADDED", "project_team", team.getId(), summary(team));
        return view(team);
    }

    public TeamView change(CurrentUser me, long id, TeamRequest request) {
        Client client = clients.lockById(request.clientId()).orElseThrow(() -> broken("Please choose a client."));
        ProjectTeam team = teams.findById(id).orElseThrow(TeamAdmin::notFound);
        if (!team.getClient().getId().equals(client.getId())) {
            throw broken("A team stays with its client. Please make a new team for another client.");
        }
        if (request.expectedVersion() == null || request.expectedVersion() != team.getVersion()) {
            throw new ApiException(ErrorCode.STALE_DATA, "Someone changed this team first. Please load the page again.");
        }
        Map<String, Object> before = summary(team);
        fill(me, team, request);
        // Developers and products are in other tables, so the version must go up here.
        em.lock(team, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        audit.recordChange(me, client.getId(), "TEAM_CHANGED", "project_team", id, before, summary(team));
        return view(team);
    }

    /** The client is locked, so two requests cannot give one product to two teams. */
    private void fill(CurrentUser me, ProjectTeam team, TeamRequest request) {
        long clientId = team.getClient().getId();
        String name = request.name().strip();
        if (teams.nameIsUsed(clientId, name, team.getId() == null ? 0 : team.getId())) {
            throw broken("This team name is already used.");
        }
        team.setName(name);
        team.setPm(request.pmId() == null ? null : person(request.pmId(), Role.PROJECT_MANAGER, "Please choose an active Project Manager."));
        team.setActive(request.active());
        teams.saveAndFlush(team);

        if (request.developerIds() != null) {
            setDevelopers(team, request.developerIds());
        }
        if (request.clientProductIds() != null || !request.active()) {
            // A closed team covers nothing, so another team can take its products.
            setProducts(team, request.active() ? request.clientProductIds() : List.of());
        }
        if (request.analyzerId() != null) {
            clientAdmin.setMainAnalyzer(me, clientId, request.analyzerId());
        }
    }

    private void setDevelopers(ProjectTeam team, List<Long> developerIds) {
        jdbc.sql("DELETE FROM team_member WHERE team_id = ?").param(team.getId()).update();
        for (Long developerId : new TreeSet<>(developerIds)) {
            person(developerId, Role.DEVELOPER, "Please choose only active developers.");
            jdbc.sql("INSERT INTO team_member (team_id, developer_id) VALUES (?, ?)").params(team.getId(), developerId).update();
        }
    }

    private void setProducts(ProjectTeam team, List<Long> clientProductIds) {
        long clientId = team.getClient().getId();
        jdbc.sql("DELETE FROM team_product WHERE team_id = ?").param(team.getId()).update();
        for (Long productId : new TreeSet<>(clientProductIds)) {
            ClientProduct product = products.findById(productId).filter(row -> row.getClient().getId() == clientId)
                    .orElseThrow(() -> broken("This product does not belong to the client."));
            if (product.getProduct() == null) {
                throw new ApiException(ErrorCode.PRODUCT_NOT_SUPPORTED, "Datasoft does not support \"" + product.getName() + "\".");
            }
            jdbc.sql("SELECT t.name FROM team_product x JOIN project_team t ON t.id = x.team_id WHERE x.client_product_id = ?").param(productId)
                    .query(String.class).optional().ifPresent(other -> {
                        throw new ApiException(ErrorCode.PRODUCT_HAS_TEAM, "\"" + product.getName() + "\" belongs to " + other + ".");
                    });
            jdbc.sql("INSERT INTO team_product (client_product_id, team_id, client_id) VALUES (?, ?, ?)").params(productId, team.getId(), clientId).update();
        }
    }

    private AppUser person(long id, Role role, String problem) {
        return users.findById(id).filter(user -> user.getRole() == role && user.getStatus() != UserStatus.DEACTIVATED)
                .orElseThrow(() -> broken(problem));
    }

    private List<AppUser> developers(ProjectTeam team) {
        List<Long> ids = jdbc.sql("SELECT developer_id FROM team_member WHERE team_id = ?").param(team.getId()).query(Long.class).list();
        return users.findAllById(ids).stream().sorted(Comparator.comparing(AppUser::getFullName)).toList();
    }

    private List<TeamProductView> products(ProjectTeam team) {
        return jdbc.sql("SELECT p.id AS client_product_id, p.name FROM team_product x JOIN client_product p ON p.id = x.client_product_id WHERE x.team_id = ? ORDER BY p.name")
                .param(team.getId()).query(TeamProductView.class).list();
    }

    private TeamView view(ProjectTeam team) {
        List<AppUser> developers = developers(team);
        Map<Long, List<String>> places = workplaces.companiesOf(developers.stream().map(AppUser::getId).toList());
        // A PM who is turned off cannot receive tickets, so the team shows "No PM".
        AppUser pm = team.getPm() == null || team.getPm().getStatus() == UserStatus.DEACTIVATED ? null : team.getPm();
        AppUser analyzer = analyzers.ofClient(team.getClient().getId(), true).stream().findFirst().orElse(null);
        return new TeamView(team.getId(), team.getName(), team.getClient().getId(), team.getClient().getName(), view(analyzer, List.of()),
                view(pm, List.of()), developers.stream().map(user -> view(user, places.getOrDefault(user.getId(), List.of()))).toList(),
                products(team), team.isActive(), team.getVersion());
    }

    private static TeamPerson view(AppUser user, List<String> companies) {
        return user == null ? null : new TeamPerson(user.getId(), user.getFullName(), user.getStatus(),
                user.getBackupUser() == null ? null : user.getBackupUser().getFullName(), companies);
    }

    private Map<String, Object> summary(ProjectTeam team) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", team.getName());
        values.put("pmId", team.getPm() == null ? null : team.getPm().getId());
        values.put("developerIds", developers(team).stream().map(AppUser::getId).toList());
        values.put("products", products(team).stream().map(TeamProductView::name).toList());
        values.put("active", team.isActive());
        return values;
    }

    private static ApiException broken(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "This team does not exist.");
    }
}
