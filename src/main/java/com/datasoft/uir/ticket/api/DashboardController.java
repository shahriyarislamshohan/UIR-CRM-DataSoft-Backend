package com.datasoft.uir.ticket.api;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import com.datasoft.uir.team.TeamController.DeveloperWorkload;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** UC23. */
@RestController
@RequestMapping("/api/v1")
public class DashboardController {

    private final Dashboard dashboard;

    DashboardController(Dashboard dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping("/dashboard")
    DashboardView dashboard(@Me CurrentUser me) {
        return dashboard.of(me);
    }

    /** work and workload have names of developers. Only the PM gets them, and only for the own teams. */
    record DashboardView(List<DashboardCard> cards, List<DashboardSection> sections, List<WorkRow> work, List<DeveloperWorkload> workload) {
    }

    /** filter is the part after "?" for the full list, or null when the number is not about tickets. */
    record DashboardCard(@NotNull String code, @NotNull String label, long value, @NotNull String hint, String filter, boolean alert) {
    }

    record DashboardSection(@NotNull String code, @NotNull String title, @NotNull String filter, long total, List<TicketRow> tickets) {
    }

    record WorkRow(@NotNull TicketRow ticket, List<String> developers, List<String> waiting) {
    }
}
