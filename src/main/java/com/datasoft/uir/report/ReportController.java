package com.datasoft.uir.report;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.user.Role;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC25. clientId is only for Datasoft: a client always gets the own company. */
@RestController
@RequestMapping("/api/v1")
public class ReportController {

    private final ReportService reports;
    private final ReportFiles files;

    ReportController(ReportService reports, ReportFiles files) {
        this.reports = reports;
        this.files = files;
    }

    @GetMapping("/reports/summary")
    ReportSummary reportSummary(
            @Me CurrentUser me,
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam(required = false) Long clientId) {
        return reports.summary(me, from, to, clientId);
    }

    @GetMapping("/reports/developers")
    List<DeveloperReportRow> reportByDeveloper(
            @Me CurrentUser me,
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam(required = false) Long clientId) {
        return reports.developers(me, from, to, clientId);
    }

    @GetMapping("/reports/summary/export")
    ResponseEntity<Resource> exportReport(
            @Me CurrentUser me,
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam(required = false) Long clientId,
            @RequestParam ExportFormat format) {
        ReportSummary report = reports.summary(me, from, to, clientId);
        boolean names = (me.role() == Role.PROJECT_MANAGER || me.role() == Role.OVERALL_ADMIN) && me.permissions().contains("REPORT_DEVELOPER");
        List<DeveloperReportRow> developers = names ? reports.developers(me, from, to, clientId) : null;
        String client = reports.clientName(me, from, to, clientId);
        String heading = "Report from " + from + " to " + to + (client == null ? "" : ", " + client);
        byte[] file = format == ExportFormat.xlsx ? files.excel(heading, report, developers) : files.pdf(heading, report, developers);
        String name = "uir-report-" + from + "-" + to + "." + format;
        return ResponseEntity.ok()
                .contentType(format == ExportFormat.xlsx ? MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet") : MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .body(new ByteArrayResource(file));
    }

    enum ExportFormat {
        xlsx,
        pdf
    }

    record ReportSummary(List<ReportCard> cards, List<ReportWeek> byWeek, List<ReportPriority> inTimeByPriority, @NotNull String chartTitle) {
    }

    record ReportCard(@NotNull String code, @NotNull String label, @NotNull String value, String hint) {
    }

    record ReportWeek(@NotNull LocalDate weekStart, List<ReportValue> values) {
    }

    record ReportValue(@NotNull String label, long tickets) {
    }

    /** percentInTime is null when there was no ticket. */
    record ReportPriority(@NotNull Priority priority, Integer percentInTime, long tickets, @NotNull String goal) {
    }

    record DeveloperReportRow(long developerId, @NotNull String fullName, long solved, long late, long reopened, String averageTime) {
    }
}
