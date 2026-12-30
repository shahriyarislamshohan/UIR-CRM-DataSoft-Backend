package com.datasoft.uir.history;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC26, for the Overall Administrator. */
@RestController
@RequestMapping("/api/v1")
public class SystemHistoryController {

    private final SystemHistory history;

    SystemHistoryController(SystemHistory history) {
        this.history = history;
    }

    @GetMapping("/admin/audit-log")
    PageResponse<SystemHistoryLine> auditLog(
            @Me CurrentUser me,
            @RequestParam(required = false) HistoryKind kind,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @Valid @ParameterObject PageQuery paging) {
        return history.page(me, kind, from, to, paging);
    }

    /** ticketNo is only for the steps of a ticket. */
    record SystemHistoryLine(@NotNull Instant at, @NotNull String actorName, @NotNull String message, @NotNull HistoryKind kind, String ticketNo) {
    }

    enum HistoryKind {
        TICKET("ticket"),
        USER("app_user"),
        LOGIN("app_user"),
        ROLE("role_permission"),
        CLIENT("client", "client_product", "product"),
        TEAM("project_team"),
        SETTING("sla_policy", "working_hours", "holiday", "app_setting");

        private final List<String> types;

        HistoryKind(String... types) {
            this.types = List.of(types);
        }

        List<String> types() {
            return types;
        }

        static HistoryKind of(String type, String action) {
            if (HistoryTexts.LOGINS.contains(action)) {
                return LOGIN;
            }
            return Arrays.stream(values()).filter(kind -> kind.types.contains(type)).findFirst().orElse(SETTING);
        }
    }
}
