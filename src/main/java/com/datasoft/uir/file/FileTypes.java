package com.datasoft.uir.file;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.tika.Tika;

/** The kinds of files that UIR takes (11.2). The content decides, and the name must fit to it. */
final class FileTypes {

    private static final String WORD = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final String EXCEL = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String TEXT = "text/plain";

    private static final Map<String, String> TYPES = Map.of("png", "image/png", "jpg", "image/jpeg", "jpeg", "image/jpeg", "pdf", "application/pdf",
            "txt", TEXT, "log", TEXT, "csv", "text/csv", "docx", WORD, "xlsx", EXCEL, "zip", "application/zip");

    private static final int MOST_ZIP_PARTS = 10_000;
    /** A small file can hold a huge one. Unpacking stops here. */
    private static final long MOST_UNPACKED = 100_000_000;
    private static final Tika TIKA = new Tika();

    private FileTypes() {
    }

    /** The real type, or empty when UIR does not take this file. */
    static Optional<String> check(String name, byte[] bytes) {
        String ending = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        String wanted = TYPES.get(ending);
        if (wanted == null || bytes.length == 0) {
            return Optional.empty();
        }
        // Without the name, so a wrong name cannot help.
        String found = TIKA.detect(bytes);
        boolean fits = switch (ending) {
            // HTML and SVG have their own types, so they are never text here.
            case "txt", "log", "csv" -> found.equals(TEXT);
            case "docx" -> isZip(found) && hasPart(bytes, "word/document.xml");
            case "xlsx" -> isZip(found) && hasPart(bytes, "xl/workbook.xml");
            case "zip" -> isZip(found);
            default -> found.equals(wanted);
        };
        return fits ? Optional.of(wanted) : Optional.empty();
    }

    private static boolean isZip(String type) {
        return type.equals("application/zip") || type.equals("application/x-tika-ooxml");
    }

    private static boolean hasPart(byte[] bytes, String part) {
        Set<String> names = new HashSet<>();
        byte[] buffer = new byte[8192];
        long unpacked = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null && names.size() < MOST_ZIP_PARTS; entry = zip.getNextEntry()) {
                names.add(entry.getName());
                if (names.contains(part) && names.contains("[Content_Types].xml")) {
                    return true;
                }
                for (int read = zip.read(buffer); read >= 0; read = zip.read(buffer)) {
                    unpacked += read;
                    if (unpacked > MOST_UNPACKED) {
                        return false;
                    }
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
        return false;
    }
}
