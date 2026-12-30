package com.datasoft.uir.user;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.audit.AuditLogService;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.user.AdminController.PermissionCell;
import com.datasoft.uir.user.AdminController.PermissionChange;
import com.datasoft.uir.user.AdminController.PermissionRow;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The grid with tick boxes (UC6). The rules of 4.2 are here, so a tick box can never break them. */
@Service
@Transactional
public class PermissionGrid {

    /** side is null when both sides can have the right. */
    private enum Right {
        TICKET_CREATE("Report a problem", Side.CLIENT),
        TICKET_REVIEW("Check, assign, reject or send a ticket", Side.CLIENT),
        TICKET_SOLVE_INSIDE("Solve inside the client’s office", Side.CLIENT),
        TICKET_CLOSE("Confirm and close", Side.CLIENT),
        TICKET_ANALYZE("Check, route or return client tickets", Side.DATASOFT),
        TICKET_PLAN("Set priority and deadline, assign developers, approve a fix", Side.DATASOFT),
        TICKET_DEVELOP("Do the development work", Side.DATASOFT),
        TICKET_GENERAL("Handle General Requests", Side.DATASOFT),
        DISPUTE_DECIDE("Decide a dispute", null),
        CLIENT_MEMBER_MANAGE("Add client members", Side.CLIENT),
        DATASOFT_MEMBER_MANAGE("Add Datasoft members and teams", Side.DATASOFT),
        CLIENT_MANAGE("Add client companies", Side.DATASOFT),
        REPORT_VIEW("See reports", null),
        REPORT_DEVELOPER("See reports by developer", Side.DATASOFT),
        HISTORY_VIEW("See full history", null),
        SYSTEM_SETTINGS("Change system settings", Side.DATASOFT);

        private final String label;
        private final Side side;

        Right(String label, Side side) {
            this.label = label;
            this.side = side;
        }

        /** The Overall Administrator always keeps every right. Reports by developer are only for the PM (UC25). */
        private boolean lockedFor(Role role) {
            if (this == REPORT_DEVELOPER) {
                return role != Role.PROJECT_MANAGER;
            }
            return role.side() == Side.SYSTEM || (side != null && side != role.side());
        }
    }

    private final RolePermissionRepository rights;
    private final PermissionRepository permissions;
    private final AuditLogService audit;

    public PermissionGrid(RolePermissionRepository rights, PermissionRepository permissions, AuditLogService audit) {
        this.rights = rights;
        this.permissions = permissions;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<PermissionRow> rows() {
        Set<RolePermission.Id> given = rights.findAll().stream().map(RolePermission::getId).collect(Collectors.toSet());
        List<PermissionRow> rows = new ArrayList<>(Arrays.stream(Right.values()).map(right -> new PermissionRow(right.name(), right.label,
                Arrays.stream(Role.values()).map(role -> new PermissionCell(role,
                        given.contains(new RolePermission.Id(role, right.name())), right.lockedFor(role))).toList())).toList());
        // Privacy rules that are fixed in the code. They are shown, but nobody can change them.
        rows.add(fixed("DEVELOPER_NAMES", "See developer names", Role.PROJECT_MANAGER, Role.DEVELOPER, Role.OVERALL_ADMIN));
        rows.add(fixed("CHAT_OTHER_COMPANY", "Chat with the other company", Role.CLIENT_SUPERVISOR, Role.ISSUE_ANALYZER, Role.OVERALL_ADMIN));
        return rows;
    }

    private static PermissionRow fixed(String code, String label, Role... allowed) {
        return new PermissionRow(code, label,
                Arrays.stream(Role.values()).map(role -> new PermissionCell(role, List.of(allowed).contains(role), true)).toList());
    }

    public List<PermissionRow> change(CurrentUser me, List<PermissionChange> changes) {
        permissions.lockByCode("SYSTEM_SETTINGS").orElseThrow();
        for (PermissionChange change : changes) {
            Right right = Arrays.stream(Right.values()).filter(each -> each.name().equals(change.code())).findFirst()
                    .orElseThrow(PermissionGrid::locked);
            if (right.lockedFor(change.role())) {
                throw locked();
            }
            RolePermission.Id id = new RolePermission.Id(change.role(), right.name());
            boolean before = rights.existsById(id);
            if (before == change.allowed()) {
                continue;
            }
            if (change.allowed()) {
                RolePermission row = new RolePermission();
                row.setId(id);
                rights.save(row);
            } else {
                rights.deleteById(id);
            }
            audit.record(me, null, change.allowed() ? "RIGHT_GIVEN" : "RIGHT_TAKEN", "role_permission", change.role() + " " + right,
                    Map.of("role", change.role().label(), "right", right.label));
        }
        rights.flush();
        return rows();
    }

    private static ApiException locked() {
        return new ApiException(ErrorCode.RULE_BROKEN, "This right cannot be given to or taken from this role.");
    }
}
