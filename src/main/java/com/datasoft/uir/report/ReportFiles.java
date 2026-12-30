package com.datasoft.uir.report;

import com.datasoft.uir.report.ReportController.DeveloperReportRow;
import com.datasoft.uir.report.ReportController.ReportSummary;
import com.datasoft.uir.report.ReportController.ReportValue;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.openpdf.text.Document;
import org.openpdf.text.FontFactory;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Component;

/** The report as Excel or PDF. It gets only what the page shows, so a file can never have more than the person may see. */
@Component
class ReportFiles {

    private static final Charset LETTERS = Charset.forName("windows-1252");

    /** One part of the report. Every row has as many cells as the head. */
    private record Table(String title, List<String> head, List<List<Object>> rows) {
    }

    /** developers is null for people who may not see their names. */
    private static List<Table> tables(ReportSummary report, List<DeveloperReportRow> developers) {
        List<Table> all = new ArrayList<>();
        all.add(new Table("Numbers", List.of("Number", "Value", "More"),
                report.cards().stream().map(card -> List.<Object>of(card.label(), card.value(), card.hint() == null ? "" : card.hint())).toList()));
        List<String> labels = report.byWeek().isEmpty() ? List.of() : report.byWeek().getFirst().values().stream().map(ReportValue::label).toList();
        List<String> head = new ArrayList<>(List.of("Week from"));
        head.addAll(labels);
        all.add(new Table(report.chartTitle(), head, report.byWeek().stream().map(week -> {
            List<Object> row = new ArrayList<>(List.of(week.weekStart().toString()));
            week.values().forEach(value -> row.add(value.tickets()));
            return row;
        }).toList()));
        all.add(new Table("Solved before the deadline", List.of("Priority", "In time", "Deadlines", "Goal"), report.inTimeByPriority().stream()
                .map(row -> List.<Object>of(word(row.priority().name()), row.percentInTime() == null ? "No ticket yet" : row.percentInTime() + "%", row.tickets(), row.goal())).toList()));
        if (developers != null) {
            all.add(new Table("By developer", List.of("Developer", "Solved", "Average time", "Late", "Opened again"), developers.stream()
                    .map(row -> List.<Object>of(row.fullName(), row.solved(), row.averageTime() == null ? "No ticket yet" : row.averageTime(), row.late(), row.reopened())).toList()));
        }
        return all;
    }

    private static String word(String name) {
        return name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
    }

    byte[] excel(String heading, ReportSummary report, List<DeveloperReportRow> developers) {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Font bold = book.createFont();
            bold.setBold(true);
            CellStyle strong = book.createCellStyle();
            strong.setFont(bold);
            // Excel shows the text and never starts it as a formula, also after someone edits the cell.
            CellStyle quoted = book.createCellStyle();
            quoted.setQuotePrefixed(true);
            CellStyle strongQuoted = book.createCellStyle();
            strongQuoted.setFont(bold);
            strongQuoted.setQuotePrefixed(true);
            for (Table table : tables(report, developers)) {
                Sheet sheet = book.createSheet(table.title());
                write(sheet.createRow(0).createCell(0), heading, strong, strongQuoted);
                Row head = sheet.createRow(2);
                for (int column = 0; column < table.head().size(); column++) {
                    write(head.createCell(column), table.head().get(column), strong, strongQuoted);
                    sheet.setColumnWidth(column, 26 * 256);
                }
                for (int line = 0; line < table.rows().size(); line++) {
                    Row row = sheet.createRow(3 + line);
                    for (int column = 0; column < table.rows().get(line).size(); column++) {
                        write(row.createCell(column), table.rows().get(line).get(column), null, quoted);
                    }
                }
            }
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Cell cell, Object value, CellStyle normal, CellStyle quoted) {
        if (value instanceof Number number) {
            cell.setCellValue(number.doubleValue());
            return;
        }
        String text = value.toString();
        // Always a text cell, never a formula.
        cell.setCellValue(text);
        boolean risky = !text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0;
        if (risky) {
            cell.setCellStyle(quoted);
        } else if (normal != null) {
            cell.setCellStyle(normal);
        }
    }

    byte[] pdf(String heading, ReportSummary report, List<DeveloperReportRow> developers) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Document page = new Document(PageSize.A4, 40, 40, 44, 40)) {
            PdfWriter.getInstance(page, out);
            page.open();
            page.add(new Paragraph("Universal Issue Register", FontFactory.getFont(FontFactory.HELVETICA, 10)));
            page.add(new Paragraph(readable(heading), FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16)));
            for (Table table : tables(report, developers)) {
                Paragraph title = new Paragraph(table.title(), FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12));
                title.setSpacingBefore(18);
                title.setSpacingAfter(6);
                page.add(title);
                PdfPTable grid = new PdfPTable(table.head().size());
                grid.setWidthPercentage(100);
                grid.setHeaderRows(1);
                table.head().forEach(text -> grid.addCell(cell(text, true)));
                table.rows().forEach(row -> row.forEach(value -> grid.addCell(cell(value.toString(), false))));
                page.add(grid);
            }
            if (tables(report, developers).stream().anyMatch(table -> table.head().stream().anyMatch(ReportFiles::isUnknown)
                    || table.rows().stream().anyMatch(row -> row.stream().anyMatch(value -> isUnknown(value.toString())))) || isUnknown(heading)) {
                page.add(new Paragraph("A question mark stands for a letter that this PDF cannot show. The Excel file has all letters.", FontFactory.getFont(FontFactory.HELVETICA, 9)));
            }
        }
        return out.toByteArray();
    }

    /** The letters of the built-in PDF font. Others, for example Bangla, would silently disappear. */
    private static boolean isUnknown(String text) {
        return !LETTERS.newEncoder().canEncode(text);
    }

    private static String readable(String text) {
        return new String(text.getBytes(LETTERS), LETTERS);
    }

    private static PdfPCell cell(String text, boolean head) {
        PdfPCell cell = new PdfPCell(new Phrase(readable(text), FontFactory.getFont(head ? FontFactory.HELVETICA_BOLD : FontFactory.HELVETICA, 9)));
        cell.setPadding(5);
        cell.setBorderColor(new Color(200, 210, 220));
        if (head) {
            cell.setBackgroundColor(new Color(233, 241, 246));
        }
        return cell;
    }
}
