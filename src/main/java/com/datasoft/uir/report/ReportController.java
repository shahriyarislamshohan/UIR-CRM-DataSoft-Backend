package com.datasoft.uir.report;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import com.datasoft.uir.ticket.api.TicketRow;
import com.datasoft.uir.ticket.domain.Priority;
import java.time.LocalDate;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC23 and UC25. Built in phase 11. */
@RestController
@RequestMapping("/api/v1")
public class ReportController {

    @GetMapping("/dashboard")
    DashboardView dashboard() {
        throw notBuiltYet();
    }

    @GetMapping("/reports/summary")
    ReportSummary reportSummary(
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam(required = false) Long clientId) {
        throw notBuiltYet();
    }

    @GetMapping("/reports/developers")
    List<DeveloperReportRow> reportByDeveloper(@RequestParam LocalDate from, @RequestParam LocalDate to) {
        throw notBuiltYet();
    }

    @GetMapping("/reports/summary/export")
    ResponseEntity<Resource> exportReport(
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam(required = false) Long clientId,
            @RequestParam ExportFormat format) {
        throw notBuiltYet();
    }

    enum ExportFormat {
        xlsx,
        pdf
    }

    record DashboardView(List<DashboardCard> cards, List<DashboardSection> sections) {
    }

    /** filter is the part after "?" for the full list. */
    record DashboardCard(String code, String label, long value, String filter, boolean alert) {
    }

    record DashboardSection(String code, String title, List<TicketRow> tickets) {
    }

    record ReportSummary(List<ReportCard> cards, List<ReportWeek> byWeek, List<ReportPriority> inTimeByPriority) {
    }

    record ReportCard(String code, String label, String value) {
    }

    record ReportWeek(LocalDate weekStart, List<ReportValue> values) {
    }

    record ReportValue(String label, long tickets) {
    }

    /** percentInTime is null when there was no ticket. */
    record ReportPriority(Priority priority, Integer percentInTime, long tickets) {
    }

    record DeveloperReportRow(long developerId, String fullName, long solved, long late, Double averageHours) {
    }
}
