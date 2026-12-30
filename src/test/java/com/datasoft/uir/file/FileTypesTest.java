package com.datasoft.uir.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class FileTypesTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
    private static final byte[] HTML = "<!DOCTYPE html><html><script>alert(1)</script></html>".getBytes();
    private static final byte[] SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"/>".getBytes();

    @Test
    void theContentDecidesAndNotTheName() throws Exception {
        assertThat(FileTypes.check("a.PNG", PNG)).contains("image/png");
        assertThat(FileTypes.check("a.txt", "Error 12".getBytes())).contains("text/plain");
        assertThat(FileTypes.check("a.csv", "a,b\n1,2".getBytes())).contains("text/csv");
        assertThat(FileTypes.check("a.pdf", "%PDF-1.7\n".getBytes())).contains("application/pdf");
        for (String name : new String[] {"a.png", "a.txt", "a.log", "a.csv", "a.pdf", "a.zip", "a.docx", "a.html", "a"}) {
            assertThat(FileTypes.check(name, HTML)).as("HTML as " + name).isEmpty();
            assertThat(FileTypes.check(name, SVG)).as("SVG as " + name).isEmpty();
        }
        assertThat(FileTypes.check("a.jpg", PNG)).isEmpty();
        assertThat(FileTypes.check("a.svg", SVG)).isEmpty();
        assertThat(FileTypes.check("a.txt", PNG)).isEmpty();
        assertThat(FileTypes.check("a.txt", new byte[0])).isEmpty();
        assertThat(FileTypes.check("a.exe", new byte[] {'M', 'Z', 0, 0})).isEmpty();
    }

    @Test
    void officeFilesNeedTheirParts() throws Exception {
        ByteArrayOutputStream excel = new ByteArrayOutputStream();
        try (XSSFWorkbook book = new XSSFWorkbook()) {
            book.createSheet();
            book.write(excel);
        }
        assertThat(FileTypes.check("a.xlsx", excel.toByteArray())).isPresent();
        assertThat(FileTypes.check("a.docx", excel.toByteArray())).isEmpty();
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(plain)) {
            zip.putNextEntry(new ZipEntry("readme.txt"));
        }
        assertThat(FileTypes.check("a.zip", plain.toByteArray())).contains("application/zip");
        assertThat(FileTypes.check("a.xlsx", plain.toByteArray())).isEmpty();
    }

    /** A small file that gets very large when it is unpacked. */
    @Test
    void unpackingStops() throws Exception {
        ByteArrayOutputStream bomb = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bomb)) {
            zip.putNextEntry(new ZipEntry("big"));
            for (int i = 0; i < 110; i++) {
                zip.write(new byte[1_000_000]);
            }
            zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zip.putNextEntry(new ZipEntry("word/document.xml"));
        }
        assertThat(FileTypes.check("a.docx", bomb.toByteArray())).isEmpty();
    }
}
