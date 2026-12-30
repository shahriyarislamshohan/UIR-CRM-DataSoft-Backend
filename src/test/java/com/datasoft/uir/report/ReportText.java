package com.datasoft.uir.report;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

/** All text of a report file, for tests. */
public final class ReportText {

    private ReportText() {
    }

    public static String read(String format, byte[] file) throws IOException {
        StringBuilder text = new StringBuilder();
        if (format.equals("xlsx")) {
            try (XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(file))) {
                DataFormatter cells = new DataFormatter();
                book.sheetIterator().forEachRemaining(sheet -> sheet.forEach(row -> row.forEach(cell -> text.append(cells.formatCellValue(cell)).append('\n'))));
            }
        } else {
            PdfReader pdf = new PdfReader(file);
            PdfTextExtractor pages = new PdfTextExtractor(pdf);
            for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
                text.append(pages.getTextFromPage(page)).append('\n');
            }
        }
        return text.toString();
    }
}
