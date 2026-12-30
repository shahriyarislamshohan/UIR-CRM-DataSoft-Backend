package com.datasoft.uir.user;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.common.settings.SettingsAdmin;
import com.datasoft.uir.deadline.DeadlineRules;
import com.datasoft.uir.deadline.DeadlineRules.Day;
import com.datasoft.uir.deadline.DeadlineRules.Policy;
import com.datasoft.uir.deadline.DeadlineUnit;
import com.datasoft.uir.ticket.domain.Priority;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC6 and UC26. The audit log comes in phase 11. */
@RestController
@RequestMapping("/api/v1")
public class AdminController {

    private final PermissionGrid grid;
    private final DeadlineRules rules;
    private final SettingsAdmin settings;

    public AdminController(PermissionGrid grid, DeadlineRules rules, SettingsAdmin settings) {
        this.grid = grid;
        this.rules = rules;
        this.settings = settings;
    }

    @GetMapping("/admin/role-permissions")
    List<PermissionRow> rolePermissions() {
        return grid.rows();
    }

    @PutMapping("/admin/role-permissions")
    List<PermissionRow> changeRolePermissions(@Me CurrentUser me, @Valid @RequestBody RolePermissionsRequest request) {
        return grid.change(me, request.changes());
    }

    @GetMapping("/admin/sla-policies")
    List<SlaPolicyView> slaPolicies() {
        return views(rules.policies());
    }

    @PutMapping("/admin/sla-policies")
    List<SlaPolicyView> changeSlaPolicies(@Me CurrentUser me, @Valid @RequestBody SlaPoliciesRequest request) {
        return views(rules.changePolicies(me, request.policies().stream()
                .map(change -> new Policy(change.priority(), change.value(), change.unit())).toList(),
                request.days() == null ? null : week(request.days())));
    }

    private static List<SlaPolicyView> views(List<Policy> policies) {
        return policies.stream().map(row -> new SlaPolicyView(row.priority(), row.value(), row.unit())).toList();
    }

    @GetMapping("/admin/working-hours")
    List<WorkingDay> workingHours() {
        return days(rules.week());
    }

    @PutMapping("/admin/working-hours")
    List<WorkingDay> changeWorkingHours(@Me CurrentUser me, @Valid @RequestBody WorkingHoursRequest request) {
        return days(rules.changeWeek(me, week(request.days())));
    }

    private static List<Day> week(List<WorkingDay> days) {
        return days.stream().map(day -> new Day(day.day(), day.working(), day.startTime(), day.endTime())).toList();
    }

    private static List<WorkingDay> days(List<Day> week) {
        return week.stream().map(day -> new WorkingDay(day.day(), day.working(), day.start(), day.end())).toList();
    }

    @GetMapping("/admin/holidays")
    List<HolidayView> holidays() {
        return holidays(rules.holidays());
    }

    @PutMapping("/admin/holidays")
    List<HolidayView> changeHolidays(@Me CurrentUser me, @Valid @RequestBody HolidaysRequest request) {
        Map<LocalDate, String> wanted = new TreeMap<>();
        for (HolidayView holiday : request.holidays()) {
            if (wanted.put(holiday.date(), holiday.name()) != null) {
                throw new ApiException(ErrorCode.RULE_BROKEN, "This day is in the list already.");
            }
        }
        return holidays(rules.changeHolidays(me, wanted));
    }

    private static List<HolidayView> holidays(Map<LocalDate, String> all) {
        return all.entrySet().stream().map(day -> new HolidayView(day.getKey(), day.getValue())).toList();
    }

    @GetMapping("/admin/settings")
    List<SettingView> settings() {
        return settings.all().stream().map(row -> new SettingView(row.getSettingKey(), row.getSettingValue(), row.getDescription())).toList();
    }

    @PutMapping("/admin/settings")
    List<SettingView> changeSettings(@Me CurrentUser me, @Valid @RequestBody SettingsRequest request) {
        Map<String, String> values = new LinkedHashMap<>();
        request.settings().forEach(change -> values.put(change.key(), change.value()));
        settings.change(me, values);
        return settings();
    }

    @GetMapping("/admin/audit-log")
    PageResponse<AuditLogRow> auditLog(
            @RequestParam(required = false) Long actorId,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @Valid @ParameterObject PageQuery paging) {
        throw notBuiltYet();
    }

    record PermissionRow(@NotNull String code, @NotNull String label, List<PermissionCell> roles) {
    }

    record PermissionCell(@NotNull Role role, boolean allowed, boolean locked) {
    }

    record PermissionChange(@NotNull Role role, @NotBlank String code, @NotNull Boolean allowed) {
    }

    record RolePermissionsRequest(@NotEmpty List<@NotNull @Valid PermissionChange> changes) {
    }

    /** value and unit are null for LOW: the PM chooses the date. */
    record SlaPolicyView(@NotNull Priority priority, Integer value, DeadlineUnit unit) {
    }

    record SlaPolicyChange(@NotNull Priority priority, @Positive Integer value, DeadlineUnit unit) {
    }

    /** With days, the working hours are saved in the same step. */
    record SlaPoliciesRequest(@NotEmpty List<@NotNull @Valid SlaPolicyChange> policies,
            @Size(min = 7, max = 7) List<@NotNull @Valid WorkingDay> days) {
    }

    record WorkingDay(@NotNull DayOfWeek day, @NotNull Boolean working, LocalTime startTime, LocalTime endTime) {
    }

    record WorkingHoursRequest(@NotNull @Size(min = 7, max = 7) List<@NotNull @Valid WorkingDay> days) {
    }

    record HolidayView(@NotNull LocalDate date, @NotBlank @Size(max = 120) String name) {
    }

    record HolidaysRequest(@NotNull @Size(max = 500) List<@NotNull @Valid HolidayView> holidays) {
    }

    record SettingView(@NotNull String key, @NotNull String value, @NotNull String description) {
    }

    record SettingChange(@NotBlank String key, @NotBlank @Size(max = 255) String value) {
    }

    record SettingsRequest(@NotEmpty List<@NotNull @Valid SettingChange> settings) {
    }

    record AuditLogRow(long id, Instant createdAt, String actorName, Role actorRole, String clientName, String action, String entityType,
            String entityId, Map<String, Object> detail) {
    }
}
