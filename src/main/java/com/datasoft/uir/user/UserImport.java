package com.datasoft.uir.user;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.user.UserController.ImportResult;
import com.datasoft.uir.user.UserController.ImportRow;
import com.datasoft.uir.user.UserController.NewUserRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipInputStream;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DataValidationHelper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Adds many people from an Excel file (UC4). Checks every row first, then invites the good ones. */
@Service
public class UserImport {

    static final int MAX_ROWS = 500;
    private static final long MAX_BYTES = 2_000_000;
    /** A small file can hold a huge one. 500 people need far less than this. */
    private static final int MAX_UNPACKED = 5_000_000;
    private static final int MAX_PARTS = 200;
    private static final String NO_EXCEL = "UIR cannot read this file. Please use an Excel file with the ending .xlsx.";
    private static final List<String> COLUMNS = List.of("Name", "Email", "Department", "Role", "Supervisor email");

    private final UserAdmin admin;
    private final AppUserRepository users;
    private final Validator validator;

    public UserImport(UserAdmin admin, AppUserRepository users, Validator validator) {
        this.admin = admin;
        this.users = users;
        this.validator = validator;
        ZipSecureFile.setMaxEntrySize(MAX_UNPACKED);
    }

    /** One line of the file. number is the line number that Excel shows. */
    private record Line(int number, String name, String email, String department, String roleText, String supervisorEmail) {
    }

    /** request is null when problem is not. boss is set when the supervisor is in the same file and has no id yet. */
    private record Checked(Line line, Role role, NewUserRequest request, String boss, String problem) {
    }

    // ---- sample file

    public byte[] template(CurrentUser me) {
        String[] roles = UserAdmin.rolesFor(me).stream().filter(role -> role != Role.OVERALL_ADMIN).map(Role::label).toArray(String[]::new);
        boolean ofClient = me.clientId() != null || me.role() == Role.OVERALL_ADMIN;
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("Members");
            Row head = sheet.createRow(0);
            for (int i = 0; i < (ofClient ? COLUMNS.size() : COLUMNS.size() - 1); i++) {
                head.createCell(i).setCellValue(COLUMNS.get(i));
                sheet.setColumnWidth(i, 28 * 256);
            }
            DataValidationHelper helper = sheet.getDataValidationHelper();
            sheet.addValidationData(helper.createValidation(helper.createExplicitListConstraint(roles),
                    new CellRangeAddressList(1, MAX_ROWS, 3, 3)));
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- reading a file

    /** asked is the company chosen by the Overall Administrator, or null for Datasoft. For everyone else it is not used. */
    @Transactional
    public ImportResult run(CurrentUser me, MultipartFile file, Long asked, boolean dryRun) {
        List<Line> lines = read(file);
        // Before the checks, so nobody is turned off between the check of a supervisor and the save.
        admin.oneAtATime();
        List<Role> allowed = UserAdmin.rolesFor(me);
        Long companyId = me.role() == Role.OVERALL_ADMIN ? asked : me.clientId();
        List<Checked> checked = check(lines, allowed, companyId);
        int invited = 0;
        if (!dryRun) {
            Map<String, Long> newBosses = new HashMap<>();
            // Supervisors first, because the Root Users of the same file need them.
            for (boolean bosses : new boolean[] {true, false}) {
                for (Checked row : checked) {
                    if (row.problem() == null && (row.role() == Role.CLIENT_SUPERVISOR) == bosses) {
                        AppUser added = admin.invite(me, withBoss(row, newBosses));
                        newBosses.put(added.getEmail(), added.getId());
                        invited++;
                    }
                }
            }
        }
        List<ImportRow> rows = checked.stream().map(row -> new ImportRow(row.line().number(), row.line().name(), row.line().email(),
                row.line().department(), row.role() == null ? row.line().roleText() : row.role().label(), row.problem())).toList();
        return new ImportResult((int) rows.stream().filter(row -> row.problem() == null).count(), invited, rows);
    }

    private static NewUserRequest withBoss(Checked row, Map<String, Long> newBosses) {
        NewUserRequest asked = row.request();
        return row.boss() == null ? asked : new NewUserRequest(asked.fullName(), asked.email(), asked.phone(), asked.department(), asked.role(),
                asked.clientId(), newBosses.get(row.boss()), null, null);
    }

    /** Unpacks without keeping anything, only to count. */
    private static void checkSize(MultipartFile file) throws IOException {
        long all = 0;
        int parts = 0;
        byte[] buffer = new byte[8192];
        try (ZipInputStream zip = new ZipInputStream(file.getInputStream())) {
            while (zip.getNextEntry() != null) {
                parts++;
                for (int read = zip.read(buffer); read >= 0; read = zip.read(buffer)) {
                    all += read;
                    if (all > MAX_UNPACKED || parts > MAX_PARTS) {
                        throw unreadable("This file has too much in it. Please copy the people to the sample file.");
                    }
                }
            }
        }
    }

    /** One file at a time, because reading needs a lot of memory for a short moment. */
    private static synchronized List<Line> read(MultipartFile file) {
        if (file.getSize() > MAX_BYTES) {
            throw new ApiException(ErrorCode.FILE_TOO_LARGE, "Please choose a file below 2 MB.");
        }
        List<Line> lines = new ArrayList<>();
        try {
            checkSize(file);
        } catch (IOException e) {
            throw unreadable(NO_EXCEL);
        }
        try (XSSFWorkbook book = new XSSFWorkbook(file.getInputStream())) {
            DataFormatter format = new DataFormatter();
            Sheet sheet = book.getSheetAt(0);
            Map<String, Integer> columns = new HashMap<>();
            Row head = sheet.getRow(0);
            if (head != null) {
                head.forEach(cell -> columns.put(format.formatCellValue(cell).strip().toLowerCase(), cell.getColumnIndex()));
            }
            for (String needed : COLUMNS.subList(0, 4)) {
                if (!columns.containsKey(needed.toLowerCase())) {
                    throw unreadable("The first line needs the columns Name, Email, Department and Role. Please use the sample file.");
                }
            }
            for (Row row : sheet) {
                List<String> texts = COLUMNS.stream().map(name -> columns.get(name.toLowerCase()))
                        .map(at -> at == null ? "" : format.formatCellValue(row.getCell(at)).strip()).toList();
                if (row.getRowNum() == 0 || texts.stream().allMatch(String::isEmpty)) {
                    continue;
                }
                if (lines.size() == MAX_ROWS) {
                    throw unreadable("The file has more than " + MAX_ROWS + " people. Please use two files.");
                }
                lines.add(new Line(row.getRowNum() + 1, texts.get(0), texts.get(1), texts.get(2), texts.get(3), texts.get(4)));
            }
        } catch (ApiException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // POI has many own errors for a file that is broken or is no Excel file.
            throw unreadable(NO_EXCEL);
        }
        if (lines.isEmpty()) {
            throw unreadable("There are no people in this file.");
        }
        return lines;
    }

    private static ApiException unreadable(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }

    // ---- checking the rows

    private List<Checked> check(List<Line> lines, List<Role> allowed, Long companyId) {
        Set<String> seen = new TreeSet<>();
        Set<String> newBosses = new TreeSet<>();
        List<Checked> first = lines.stream().map(line -> {
            Checked row = checkAlone(line, allowed, companyId, seen);
            if (row.problem() == null && row.role() == Role.CLIENT_SUPERVISOR) {
                newBosses.add(row.request().email());
            }
            return row;
        }).toList();
        return first.stream().map(row -> row.problem() == null && row.role() == Role.ROOT_USER ? withSupervisor(row, companyId, newBosses) : row)
                .toList();
    }

    private Checked checkAlone(Line line, List<Role> allowed, Long companyId, Set<String> seen) {
        Role role = allowed.stream().filter(each -> each.label().equalsIgnoreCase(line.roleText())).findFirst().orElse(null);
        // An Overall Administrator is never made from a list, and a list is for one company or for Datasoft.
        if (role == null || role == Role.OVERALL_ADMIN || (role.side() == Side.CLIENT) != (companyId != null)) {
            return new Checked(line, null, null, null, "Role is not right");
        }
        String email = UserAdmin.normal(line.email());
        NewUserRequest request = new NewUserRequest(line.name(), email, null, line.department(), role, companyId, null, null, null);
        Set<String> wrong = new TreeSet<>();
        for (ConstraintViolation<NewUserRequest> violation : validator.validate(request)) {
            wrong.add(violation.getPropertyPath().toString());
        }
        String problem = null;
        if (wrong.contains("fullName")) {
            problem = line.name().isEmpty() ? "Name is missing" : "Name is too long";
        } else if (wrong.contains("email")) {
            problem = "Email is not right";
        } else if (wrong.contains("department")) {
            problem = "Department is too long";
        } else if (!seen.add(withoutAccents(email))) {
            problem = "Email is in the file twice";
        } else if (users.existsByEmail(email)) {
            problem = "Email is already used";
        }
        return new Checked(line, role, request, null, problem);
    }

    /** The database thinks that "josé" and "jose" are the same. */
    private static String withoutAccents(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    /** Without an email in the file, the only supervisor of the company is used. */
    private Checked withSupervisor(Checked row, Long companyId, Set<String> newBosses) {
        String email = UserAdmin.normal(row.line().supervisorEmail());
        if (!email.isEmpty() && newBosses.contains(email)) {
            return new Checked(row.line(), row.role(), row.request(), email, null);
        }
        List<AppUser> bosses = new ArrayList<>(users.others(0, Role.CLIENT_SUPERVISOR, companyId, UserStatus.ACTIVE));
        bosses.addAll(users.others(0, Role.CLIENT_SUPERVISOR, companyId, UserStatus.INVITED));
        List<AppUser> fitting = email.isEmpty() ? bosses : bosses.stream().filter(boss -> boss.getEmail().equalsIgnoreCase(email)).toList();
        if (fitting.size() != 1) {
            return new Checked(row.line(), row.role(), null, null, email.isEmpty() ? "Supervisor is missing" : "Supervisor is not known");
        }
        NewUserRequest asked = row.request();
        return new Checked(row.line(), row.role(), new NewUserRequest(asked.fullName(), asked.email(), null, asked.department(), asked.role(),
                companyId, fitting.getFirst().getId(), null, null), null, null);
    }
}
