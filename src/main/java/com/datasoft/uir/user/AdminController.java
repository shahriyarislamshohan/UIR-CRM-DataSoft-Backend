package com.datasoft.uir.user;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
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
import java.util.List;
import java.util.Map;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC6 and UC26. Built in phases 3 and 11. */
@RestController
@RequestMapping("/api/v1")
public class AdminController {

    @GetMapping("/admin/role-permissions")
    List<PermissionRow> rolePermissions() {
        throw notBuiltYet();
    }

    @PutMapping("/admin/role-permissions")
    List<PermissionRow> changeRolePermissions(@Valid @RequestBody RolePermissionsRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/admin/sla-policies")
    List<SlaPolicyView> slaPolicies() {
        throw notBuiltYet();
    }

    @PutMapping("/admin/sla-policies")
    List<SlaPolicyView> changeSlaPolicies(@Valid @RequestBody SlaPoliciesRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/admin/working-hours")
    List<WorkingDay> workingHours() {
        throw notBuiltYet();
    }

    @PutMapping("/admin/working-hours")
    List<WorkingDay> changeWorkingHours(@Valid @RequestBody WorkingHoursRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/admin/holidays")
    List<HolidayView> holidays() {
        throw notBuiltYet();
    }

    @PutMapping("/admin/holidays")
    List<HolidayView> changeHolidays(@Valid @RequestBody HolidaysRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/admin/settings")
    List<SettingView> settings() {
        throw notBuiltYet();
    }

    @PutMapping("/admin/settings")
    List<SettingView> changeSettings(@Valid @RequestBody SettingsRequest request) {
        throw notBuiltYet();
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

    record PermissionRow(String code, String label, List<PermissionCell> roles) {
    }

    record PermissionCell(Role role, boolean allowed, boolean locked) {
    }

    record PermissionChange(@NotNull Role role, @NotBlank String code, @NotNull Boolean allowed) {
    }

    record RolePermissionsRequest(@NotEmpty List<@NotNull @Valid PermissionChange> changes) {
    }

    /** value and unit are null for LOW: the PM chooses the date. */
    record SlaPolicyView(Priority priority, Integer value, DeadlineUnit unit) {
    }

    record SlaPolicyChange(@NotNull Priority priority, @Positive Integer value, DeadlineUnit unit) {
    }

    record SlaPoliciesRequest(@NotEmpty List<@NotNull @Valid SlaPolicyChange> policies) {
    }

    record WorkingDay(@NotNull DayOfWeek day, @NotNull Boolean working, LocalTime startTime, LocalTime endTime) {
    }

    record WorkingHoursRequest(@NotNull @Size(min = 7, max = 7) List<@NotNull @Valid WorkingDay> days) {
    }

    record HolidayView(@NotNull LocalDate date, @NotBlank @Size(max = 120) String name) {
    }

    record HolidaysRequest(@NotNull List<@NotNull @Valid HolidayView> holidays) {
    }

    record SettingView(String key, String value, String description) {
    }

    record SettingChange(@NotBlank String key, @NotBlank @Size(max = 255) String value) {
    }

    record SettingsRequest(@NotEmpty List<@NotNull @Valid SettingChange> settings) {
    }

    record AuditLogRow(long id, Instant createdAt, String actorName, Role actorRole, String clientName, String action, String entityType,
            String entityId, Map<String, Object> detail) {
    }
}
