package com.datasoft.uir.user;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.PasswordLinks;
import com.datasoft.uir.client.Client;
import com.datasoft.uir.client.ClientRepository;
import com.datasoft.uir.common.audit.AuditLogService;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.ticket.OpenWork;
import com.datasoft.uir.user.UserController.ChangeUserRequest;
import com.datasoft.uir.user.UserController.DeactivationCheck;
import com.datasoft.uir.user.UserController.LeavePeriod;
import com.datasoft.uir.user.UserController.NewUserRequest;
import com.datasoft.uir.user.UserController.PersonOption;
import com.datasoft.uir.user.UserController.ProfileView;
import com.datasoft.uir.user.UserController.UserView;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** People of client companies and of Datasoft (UC4 and UC5). */
@Service
@Transactional
public class UserAdmin {

    private final AppUserRepository users;
    private final UserLeaveRepository leaves;
    private final PermissionRepository permissions;
    private final ClientRepository clients;
    private final PasswordLinks links;
    private final OpenWork work;
    private final Workplaces workplaces;
    private final AuditLogService audit;
    private final EntityManager em;

    public UserAdmin(AppUserRepository users, UserLeaveRepository leaves, PermissionRepository permissions, ClientRepository clients,
            PasswordLinks links, OpenWork work, Workplaces workplaces, AuditLogService audit, EntityManager em) {
        this.users = users;
        this.leaves = leaves;
        this.permissions = permissions;
        this.clients = clients;
        this.links = links;
        this.work = work;
        this.workplaces = workplaces;
        this.audit = audit;
        this.em = em;
    }

    // ---- who may manage whom

    /** The roles that this person may see and give. */
    static List<Role> rolesFor(CurrentUser me) {
        if (me.role() == Role.OVERALL_ADMIN) {
            return List.of(Role.values());
        }
        boolean ofClient = me.clientId() != null;
        if (!me.permissions().contains(ofClient ? "CLIENT_MEMBER_MANAGE" : "DATASOFT_MEMBER_MANAGE")) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You are not allowed to do this.");
        }
        return Arrays.stream(Role.values()).filter(role -> role.side() == (ofClient ? Side.CLIENT : Side.DATASOFT)).toList();
    }

    /** The company for a new person. For a client user it is always the own one. What the request says is not used. */
    Client companyFor(CurrentUser me, Role role, Long asked) {
        if (!rolesFor(me).contains(role)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You cannot give this role.");
        }
        if (role.side() != Side.CLIENT) {
            if (me.role() == Role.OVERALL_ADMIN && asked != null) {
                throw broken("A person of a client company cannot get a Datasoft role.");
            }
            return null;
        }
        Long id = me.role() == Role.OVERALL_ADMIN ? asked : me.clientId();
        if (id == null) {
            throw broken("Please choose a company.");
        }
        return clients.findById(id).orElseThrow(() -> broken("Please choose a company."));
    }

    /** Someone else's people do not exist for this person, so the answer is 404. */
    private AppUser mine(CurrentUser me, AppUser user) {
        boolean sameCompany = me.role() == Role.OVERALL_ADMIN || Objects.equals(me.clientId(), idOf(user.getClient()));
        if (!sameCompany || !rolesFor(me).contains(user.getRole())) {
            throw notFound();
        }
        return user;
    }

    private AppUser lockMine(CurrentUser me, long id) {
        return mine(me, users.lockById(id).orElseThrow(UserAdmin::notFound));
    }

    /**
     * Changes of roles and of closed accounts wait for each other. Otherwise two requests at the same moment could each
     * think that the other Overall Administrator stays, or choose a supervisor or backup who is just being turned off. Must be the first query of the transaction.
     */
    void oneAtATime() {
        permissions.lockByCode("SYSTEM_SETTINGS").orElseThrow();
    }

    private boolean isLastOverallAdmin(AppUser user) {
        return user.getRole() == Role.OVERALL_ADMIN && user.getStatus() == UserStatus.ACTIVE
                && users.countByRoleAndStatus(Role.OVERALL_ADMIN, UserStatus.ACTIVE) <= 1;
    }

    // ---- reading

    @Transactional(readOnly = true)
    public PageResponse<UserView> list(CurrentUser me, String q, Role role, UserStatus status, Long clientId, PageQuery paging) {
        List<Role> roles = rolesFor(me).stream().filter(each -> role == null || each == role).toList();
        Long company = me.role() == Role.OVERALL_ADMIN ? clientId : me.clientId();
        String text = "%" + (q == null ? "" : q.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_")) + "%";
        Page<AppUser> page = roles.isEmpty() ? Page.empty(paging.toPageable(Sort.unsorted()))
                : users.search(roles, company, status, text, paging.toPageable(Sort.by("fullName", "id")));
        return new PageResponse<>(views(me, page.getContent()), page.getNumber(), page.getSize(), page.getTotalElements());
    }

    private UserView view(CurrentUser me, AppUser user) {
        users.flush();
        return views(me, List.of(user)).getFirst();
    }

    private List<UserView> views(CurrentUser me, List<AppUser> people) {
        List<Long> ids = people.stream().map(AppUser::getId).toList();
        Map<Long, List<LeavePeriod>> leave = ids.isEmpty() ? Map.of() : leaves.ofUsers(ids).stream().collect(Collectors.groupingBy(
                row -> row.getUser().getId(), Collectors.mapping(row -> new LeavePeriod(row.getStartDate(), row.getEndDate()), Collectors.toList())));
        Map<Long, List<String>> places = workplaces.companiesOf(ids);
        Map<Long, Integer> led = workplaces.teamsLedBy(ids);
        return people.stream().map(user -> new UserView(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), user.getDepartment(),
                user.getRole(), user.getRole().label(), user.getStatus(), idOf(user.getClient()),
                user.getClient() == null ? null : user.getClient().getName(),
                user.getSupervisor() == null ? null : user.getSupervisor().getId(),
                user.getSupervisor() == null ? null : user.getSupervisor().getFullName(),
                user.getBackupUser() == null ? null : user.getBackupUser().getId(),
                user.getBackupUser() == null ? null : user.getBackupUser().getFullName(),
                leave.getOrDefault(user.getId(), List.of()), places.getOrDefault(user.getId(), List.of()), led.getOrDefault(user.getId(), 0),
                user.getId() != me.id() && !isLastOverallAdmin(user), user.getLastLoginAt(), user.getVersion())).toList();
    }

    // ---- adding and changing

    public UserView add(CurrentUser me, NewUserRequest request) {
        AppUser user = invite(me, request);
        return view(me, user);
    }

    /** Saves the person and sends the invitation. Also used by the Excel list. */
    public AppUser invite(CurrentUser me, NewUserRequest request) {
        oneAtATime();
        return invite(me, request, companyFor(me, request.role(), request.clientId()));
    }

    /** For the person who adds the client. The right to do that is checked already, so no right for members is needed. */
    public void inviteFirstAdmin(CurrentUser me, Client company, String name, String email, String phone) {
        invite(me, new NewUserRequest(name, email, phone, null, Role.CLIENT_ADMIN, company.getId(), null, null, null), company);
    }

    private AppUser invite(CurrentUser me, NewUserRequest request, Client company) {
        needsActive(company);
        String email = normal(request.email());
        if (users.existsByEmail(email)) {
            throw broken("This email is already used in UIR.");
        }
        AppUser user = new AppUser();
        user.setEmail(email);
        user.setClient(company);
        user.setRole(request.role());
        user.setFullName(request.fullName().strip());
        user.setPhone(blankToNull(request.phone()));
        user.setDepartment(blankToNull(request.department()));
        user.setSupervisor(supervisorFor(request.role(), company, request.supervisorId()));
        users.save(user);
        user.setBackupUser(backupFor(user, request.backupUserId()));
        saveLeave(user, request.leave());
        links.send(user);
        audit.record(me, idOf(company), "USER_INVITED", "app_user", user.getId(),
                Map.of("name", user.getFullName(), "email", email, "role", user.getRole().name()));
        return user;
    }

    public UserView change(CurrentUser me, long id, ChangeUserRequest request) {
        oneAtATime();
        AppUser user = lockMine(me, id);
        if (user.getVersion() != request.expectedVersion()) {
            throw new ApiException(ErrorCode.STALE_DATA, "Someone changed this person first. Please load the page again.");
        }
        Map<String, Object> before = summary(user);
        if (request.role() != user.getRole()) {
            changeRole(me, user, request.role());
        }
        user.setFullName(request.fullName().strip());
        user.setPhone(blankToNull(request.phone()));
        user.setDepartment(blankToNull(request.department()));
        user.setSupervisor(supervisorFor(user.getRole(), user.getClient(), request.supervisorId()));
        user.setBackupUser(backupFor(user, request.backupUserId()));
        if (request.leave() != null) {
            saveLeave(user, request.leave());
        }
        audit.recordChange(me, idOf(user.getClient()), "USER_CHANGED", "app_user", id, before, summary(user));
        return view(me, user);
    }

    private void changeRole(CurrentUser me, AppUser user, Role role) {
        if (user.getId() == me.id()) {
            throw broken("You cannot change your own role.");
        }
        if (!rolesFor(me).contains(role)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You cannot give this role.");
        }
        if ((role.side() == Side.CLIENT) != (user.getClient() != null)) {
            throw broken("A person of a client company cannot get a Datasoft role, and the other way round.");
        }
        if (isLastOverallAdmin(user)) {
            throw lastOverallAdmin();
        }
        if (work.count(user) > 0 || users.countRootUsersOf(user.getId()) > 0) {
            throw broken("This person still has open work. Please give it to someone else first.");
        }
        if (workplaces.isLinked(user.getId())) {
            throw broken("This person still works for a client. Please take them out of the teams and clients first.");
        }
        users.withBackup(user.getId()).forEach(other -> other.setBackupUser(null));
        user.setBackupUser(null);
        user.setSupervisor(null);
        user.setRole(role);
    }

    public void resendInvite(CurrentUser me, long id) {
        AppUser user = lockMine(me, id);
        needsActive(user.getClient());
        if (user.getStatus() != UserStatus.INVITED) {
            throw broken("This person has a password already.");
        }
        links.send(user);
        audit.record(me, idOf(user.getClient()), "INVITE_SENT_AGAIN", "app_user", id, null);
    }

    // ---- turning off and on

    @Transactional(readOnly = true)
    public DeactivationCheck check(CurrentUser me, long id) {
        AppUser user = mine(me, users.findWithClient(id).orElseThrow(UserAdmin::notFound));
        int rootUsers = users.countRootUsersOf(id);
        boolean developer = user.getRole() == Role.DEVELOPER;
        int open = work.count(user);
        return new DeactivationCheck(open, rootUsers, !developer && (open > 0 || rootUsers > 0),
                developer ? List.of() : successors(user).stream().map(other -> new PersonOption(other.getId(), other.getFullName())).toList(),
                developer ? work.countByPm(id) : List.of(),
                developer ? List.of() : work.list(user));
    }

    private List<AppUser> successors(AppUser user) {
        return users.others(user.getId(), user.getRole(), idOf(user.getClient()), UserStatus.ACTIVE);
    }

    public void deactivate(CurrentUser me, long id, Long takeOverId) {
        oneAtATime();
        AppUser user = lockMine(me, id);
        if (id == me.id()) {
            throw broken("You cannot turn off your own account.");
        }
        if (user.getStatus() == UserStatus.DEACTIVATED) {
            throw broken("This account is turned off already.");
        }
        if (isLastOverallAdmin(user)) {
            throw lastOverallAdmin();
        }
        if (user.getRole() != Role.DEVELOPER && (work.count(user) > 0 || users.countRootUsersOf(id) > 0)) {
            AppUser next = successors(user).stream().filter(other -> other.getId().equals(takeOverId)).findFirst()
                    .orElseThrow(() -> broken("Please choose who takes over the open tickets. It must be someone with the same role."));
            work.handOver(user, next, me);
            users.rootUsersOf(id).forEach(rootUser -> rootUser.setSupervisor(next));
        }
        if (user.getRole() == Role.DEVELOPER) {
            work.tellPms(user, me);
        }
        users.withBackup(id).forEach(other -> other.setBackupUser(null));
        user.setStatus(UserStatus.DEACTIVATED);
        audit.record(me, idOf(user.getClient()), "USER_TURNED_OFF", "app_user", id,
                takeOverId == null ? Map.of("name", user.getFullName()) : Map.of("name", user.getFullName(), "takeOverUserId", takeOverId));
        users.flush();
        links.closeEverything(id);
    }

    public UserView activate(CurrentUser me, long id) {
        oneAtATime();
        AppUser user = lockMine(me, id);
        if (user.getStatus() != UserStatus.DEACTIVATED) {
            throw broken("This account is not turned off.");
        }
        needsActive(user.getClient());
        if (user.getRole() == Role.ROOT_USER && !maySupervise(user.getSupervisor(), user.getClient())) {
            throw broken("Please choose a supervisor for this person first, with Edit.");
        }
        user.setStatus(user.getPasswordHash() == null ? UserStatus.INVITED : UserStatus.ACTIVE);
        if (user.getStatus() == UserStatus.INVITED) {
            links.send(user);
        }
        audit.record(me, idOf(user.getClient()), "USER_TURNED_ON", "app_user", id, Map.of("name", user.getFullName()));
        return view(me, user);
    }

    // ---- the own profile

    @Transactional(readOnly = true)
    public ProfileView profile(CurrentUser me) {
        AppUser user = users.findWithClient(me.id()).orElseThrow(UserAdmin::notFound);
        AppUser backup = user.getRole() == Role.DEVELOPER ? null : user.getBackupUser();
        return new ProfileView(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), user.getDepartment(), user.getRole(), user.getRole().label(),
                user.getClient() == null ? null : user.getClient().getName(), user.getSupervisor() == null ? null : user.getSupervisor().getFullName(),
                backup == null ? null : backup.getFullName(), leaveOf(user), workplaces.companiesOf(List.of(me.id())).getOrDefault(me.id(), List.of()),
                user.getLastLoginAt());
    }

    /** Only the phone number. Name, department and role are changed by the administrator, because the history of the tickets depends on them. */
    public ProfileView changeProfile(CurrentUser me, String phone) {
        AppUser user = users.lockById(me.id()).orElseThrow(UserAdmin::notFound);
        Map<String, Object> before = summary(user);
        user.setPhone(blankToNull(phone));
        audit.recordChange(me, idOf(user.getClient()), "USER_CHANGED", "app_user", me.id(), before, summary(user));
        return profile(me);
    }

    // ---- backup and leave

    /** The person or their administrator. */
    private AppUser meOrMine(CurrentUser me, long id) {
        return id == me.id() ? users.lockById(id).orElseThrow(UserAdmin::notFound) : lockMine(me, id);
    }

    /** No answer with the name of the backup: a developer may not learn the names of other developers this way. */
    public void setBackup(CurrentUser me, long id, Long backupId) {
        oneAtATime();
        AppUser user = meOrMine(me, id);
        Map<String, Object> before = summary(user);
        user.setBackupUser(backupFor(user, backupId));
        audit.recordChange(me, idOf(user.getClient()), "USER_CHANGED", "app_user", id, before, summary(user));
    }

    public void setLeave(CurrentUser me, long id, List<LeavePeriod> periods) {
        AppUser user = meOrMine(me, id);
        Map<String, Object> before = summary(user);
        saveLeave(user, periods);
        audit.recordChange(me, idOf(user.getClient()), "USER_CHANGED", "app_user", id, before, summary(user));
    }

    private AppUser backupFor(AppUser user, Long backupId) {
        if (backupId == null) {
            return null;
        }
        return users.findById(backupId).filter(backup -> !backup.getId().equals(user.getId()) && backup.getRole() == user.getRole()
                        && Objects.equals(idOf(backup.getClient()), idOf(user.getClient())) && backup.getStatus() != UserStatus.DEACTIVATED)
                .orElseThrow(() -> broken("The backup must be another person with the same role and company."));
    }

    private AppUser supervisorFor(Role role, Client company, Long supervisorId) {
        if (role != Role.ROOT_USER) {
            return null;
        }
        return (supervisorId == null ? Optional.<AppUser>empty() : users.findById(supervisorId))
                .filter(boss -> maySupervise(boss, company))
                .orElseThrow(() -> broken("Please choose which supervisor gets their tickets."));
    }

    private static boolean maySupervise(AppUser boss, Client company) {
        return boss != null && boss.getRole() == Role.CLIENT_SUPERVISOR && boss.getStatus() != UserStatus.DEACTIVATED
                && Objects.equals(idOf(boss.getClient()), idOf(company));
    }

    /** Nobody of a closed company can log in, so an invitation would never arrive. */
    private static void needsActive(Client company) {
        if (company != null && !company.isActive()) {
            throw broken("This company is turned off.");
        }
    }

    private void saveLeave(AppUser user, List<LeavePeriod> periods) {
        List<LeavePeriod> sorted = (periods == null ? List.<LeavePeriod>of() : periods).stream()
                .sorted(Comparator.comparing(LeavePeriod::startDate)).toList();
        for (int i = 0; i < sorted.size(); i++) {
            if (sorted.get(i).endDate().isBefore(sorted.get(i).startDate())) {
                throw broken("The last leave day is before the first one.");
            }
            if (i > 0 && !sorted.get(i).startDate().isAfter(sorted.get(i - 1).endDate())) {
                throw broken("Two leave times have the same day.");
            }
        }
        if (sorted.equals(leaveOf(user))) {
            return;
        }
        leaves.deleteOf(user.getId());
        for (LeavePeriod period : sorted) {
            UserLeave row = new UserLeave();
            row.setUser(user);
            row.setStartDate(period.startDate());
            row.setEndDate(period.endDate());
            leaves.save(row);
        }
        // The leave is in another table. Without this, a form that was opened before would write the old leave back.
        users.flush();
        em.lock(user, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
    }

    // ---- small helpers

    private List<LeavePeriod> leaveOf(AppUser user) {
        return leaves.ofUsers(List.of(user.getId())).stream().map(row -> new LeavePeriod(row.getStartDate(), row.getEndDate())).toList();
    }

    private Map<String, Object> summary(AppUser user) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", user.getFullName());
        values.put("phone", user.getPhone());
        values.put("department", user.getDepartment());
        values.put("role", user.getRole().name());
        values.put("supervisorId", user.getSupervisor() == null ? null : user.getSupervisor().getId());
        values.put("backupUserId", user.getBackupUser() == null ? null : user.getBackupUser().getId());
        values.put("leave", leaveOf(user).stream().map(period -> period.startDate() + " to " + period.endDate()).toList());
        return values;
    }

    static Long idOf(Client client) {
        return client == null ? null : client.getId();
    }

    static String normal(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    private static ApiException broken(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }

    private static ApiException lastOverallAdmin() {
        return broken("This is the last Overall Administrator. Nobody could change the system without them.");
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "This person does not exist.");
    }
}
