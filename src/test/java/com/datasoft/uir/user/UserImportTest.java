package com.datasoft.uir.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.FlowTest;
import com.datasoft.uir.client.Client;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

class UserImportTest extends FlowTest {

    private static final String[] HEAD = {"Name", "Email", "Department", "Role", "Supervisor email"};

    private Client client;
    private Browser admin;
    private String tag;

    @BeforeEach
    void logInAdministrator() throws Exception {
        client = save(data -> data.client());
        admin = logIn(person(Role.CLIENT_ADMIN, client));
        tag = String.valueOf(System.nanoTime());
    }

    private static byte[] excel(String[]... rows) throws Exception {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet();
            for (int i = 0; i < rows.length; i++) {
                Row row = sheet.createRow(i);
                for (int j = 0; j < rows[i].length; j++) {
                    row.createCell(j).setCellValue(rows[i][j]);
                }
            }
            book.write(out);
            return out.toByteArray();
        }
    }

    private ResultActions upload(byte[] file, String query) throws Exception {
        return admin.upload("/users/import" + query, new MockMultipartFile("file", "new-members.xlsx", null, file));
    }

    private int people() {
        return jdbc.sql("SELECT COUNT(*) FROM app_user WHERE client_id = ?").param(client.getId()).query(Integer.class).single();
    }

    @Test
    void oneBadRowDoesNotStopTheOthers() throws Exception {
        String boss = "boss" + tag + "@example.com";
        byte[] file = excel(HEAD,
                new String[] {"Jahid Karim", "jahid" + tag + "@example.com", "Uttara branch", "Root User", boss},
                new String[] {"Moni Begum", "moni-example.com", "Uttara branch", "Root User", boss},
                new String[] {"New Boss", boss, "Head office", "client supervisor"},
                new String[] {"", "", "", "", ""},
                new String[] {"Tareq Aziz", "tareq" + tag + "@example.com", "IT support", "Internal Solver"});

        upload(file, "?dryRun=true").andExpect(status().isOk()).andExpect(jsonPath("$.ready").value(3)).andExpect(jsonPath("$.invited").value(0));
        assertThat(people()).isEqualTo(1);

        upload(file, "").andExpect(status().isOk()).andExpect(jsonPath("$.invited").value(3))
                .andExpect(jsonPath("$.rows.length()").value(4))
                .andExpect(jsonPath("$.rows[1].rowNumber").value(3)).andExpect(jsonPath("$.rows[1].problem").value("Email is not right"))
                .andExpect(jsonPath("$.rows[3].rowNumber").value(6)).andExpect(jsonPath("$.rows[3].problem").isEmpty());
        assertThat(people()).isEqualTo(4);
        assertThat(jdbc.sql("SELECT s.email FROM app_user u JOIN app_user s ON s.id = u.supervisor_id WHERE u.email = ?")
                .param("jahid" + tag + "@example.com").query(String.class).single()).isEqualTo(boss);
        assertThat(linkTokenFor("tareq" + tag + "@example.com")).isNotEmpty();
    }

    @Test
    void everyKindOfProblemIsNamed() throws Exception {
        AppUser known = person(Role.INTERNAL_SOLVER, client);
        AppUser stranger = person(Role.CLIENT_SUPERVISOR, save(data -> data.client()));
        String twice = "twice" + tag + "@example.com";
        upload(excel(HEAD,
                new String[] {"", "a" + tag + "@example.com", "", "Internal Solver"},
                new String[] {"A", "b" + tag + "@example.com", "", "Developer"},
                new String[] {"A", known.getEmail().toUpperCase(), "", "Internal Solver"},
                new String[] {"A", twice, "", "Internal Solver"},
                new String[] {"A", twice, "", "Internal Solver"},
                new String[] {"A", "c" + tag + "@example.com", "", "Root User"},
                new String[] {"A", "d" + tag + "@example.com", "", "Root User", stranger.getEmail()}), "?dryRun=true")
                .andExpect(jsonPath("$.rows[*].problem").value(org.hamcrest.Matchers.contains("Name is missing", "Role is not right",
                        "Email is already used", null, "Email is in the file twice", "Supervisor is missing", "Supervisor is not known")));
    }

    @Test
    void theCompanyInTheRequestIsNotUsed() throws Exception {
        Client other = save(data -> data.client());
        String email = "solver" + tag + "@example.com";
        upload(excel(HEAD, new String[] {"A", email, "", "Internal Solver"}), "?clientId=" + other.getId()).andExpect(jsonPath("$.invited").value(1));
        assertThat(jdbc.sql("SELECT client_id FROM app_user WHERE email = ?").param(email).query(Long.class).single()).isEqualTo(client.getId());
    }

    @Test
    void aFileThatIsNotRightIsRefused() throws Exception {
        upload("This is no Excel file".getBytes(), "").andExpect(status().is(422));
        upload(excel(HEAD), "").andExpect(status().is(422));
        upload(excel(new String[] {"Something"}, new String[] {"else"}), "").andExpect(status().is(422));
        upload(new byte[2_000_001], "").andExpect(status().is(413));
        String[][] rows = IntStream.rangeClosed(0, 501).mapToObj(i -> i == 0 ? HEAD
                : new String[] {"A", "many" + i + tag + "@example.com", "", "Internal Solver"}).toArray(String[][]::new);
        upload(excel(rows), "?dryRun=true").andExpect(status().is(422)).andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("500")));
        assertThat(people()).isEqualTo(1);
    }

    /** A small file that gets very large when it is unpacked. */
    @Test
    void aFileWithTooMuchInItIsRefused() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (int part = 0; part < 4; part++) {
                zip.putNextEntry(new ZipEntry("xl/worksheets/sheet" + part + ".xml"));
                zip.write(new byte[2_000_000]);
            }
        }
        assertThat(out.size()).isLessThan(100_000);
        upload(out.toByteArray(), "").andExpect(status().is(422)).andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("too much")));
    }

    @Test
    void theSameEmailWithAnAccentIsFoundBeforeTheSave() throws Exception {
        upload(excel(HEAD, new String[] {"A", "jose" + tag + "@example.com", "", "Internal Solver"},
                new String[] {"B", "josé" + tag + "@example.com", "", "Internal Solver"}), "").andExpect(status().isOk())
                .andExpect(jsonPath("$.invited").value(1)).andExpect(jsonPath("$.rows[1].problem").value("Email is in the file twice"));
    }

    @Test
    void theSampleFileCanBeRead() throws Exception {
        byte[] sample = admin.get("/users/import/template").andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(sample))) {
            List<String> head = new ArrayList<>();
            book.getSheetAt(0).getRow(0).forEach(cell -> head.add(cell.getStringCellValue()));
            assertThat(head).containsExactly(HEAD);
        }
    }
}
