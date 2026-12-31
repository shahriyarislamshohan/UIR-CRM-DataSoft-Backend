package com.datasoft.uir.demo;

import com.datasoft.uir.client.Client;
import com.datasoft.uir.client.ClientProduct;
import com.datasoft.uir.client.ClientRepository;
import com.datasoft.uir.client.Product;
import com.datasoft.uir.config.UirProperties;
import com.datasoft.uir.team.ProjectTeam;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Made-up people and companies from the design, to try UIR on a developer computer. All have the password in application-dev.yml.
 * The start stops when they are turned on outside the profile dev.
 */
@Component
@Order(2)
public class DemoPeople implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoPeople.class);

    private final EntityManager em;
    private final ClientRepository clients;
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final TransactionTemplate transaction;
    private final boolean on;
    private final String password;

    private final Map<String, AppUser> people = new HashMap<>();
    private final Map<String, Product> products = new HashMap<>();

    public DemoPeople(EntityManager em, ClientRepository clients, JdbcClient jdbc, PasswordEncoder passwords, UirProperties settings,
            Environment environment, PlatformTransactionManager transactions) {
        this.em = em;
        this.clients = clients;
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.transaction = new TransactionTemplate(transactions);
        this.on = settings.demoData();
        this.password = settings.demoPassword();
        if (on && !environment.acceptsProfiles(Profiles.of("dev"))) {
            throw new IllegalStateException("Demo people are only for the profile dev. Turn off uir.demo-data.");
        }
        if (on && settings.baseUrl().startsWith("https://") && !lanTest(settings, environment)) {
            throw new IllegalStateException("The address in UIR_BASE_URL is for real use. Start UIR without the profile dev, or everyone could log in as a demo person.");
        }
    }

    /** start-lan-test.ps1: only with its own setting, and only at a plain number address. A real name of a server is never a test. */
    private static boolean lanTest(UirProperties settings, Environment environment) {
        return environment.getProperty("uir.lan-test", Boolean.class, false) && settings.baseUrl().matches("https://\\d{1,3}(\\.\\d{1,3}){3}:\\d+");
    }

    @Override
    public void run(ApplicationArguments arguments) {
        if (on && password != null && !password.isBlank()) {
            transaction.executeWithoutResult(status -> make());
        }
    }

    void make() {
        if (clients.count() > 0) {
            return;
        }
        String hash = passwords.encode(password);
        for (String name : List.of("Loan repayment", "SMS service", "Agent app", "Branch portal", "Statements", "Reports", "Cheque service")) {
            Product product = new Product();
            product.setName(name);
            em.persist(product);
            products.put(name, product);
        }

        Client bkash = client("BKASH", "bKash", "Payments");
        person(bkash, "Nusrat Jahan", "nusrat", "Customer service", Role.CLIENT_SUPERVISOR, hash);
        person(bkash, "Sabina Yasmin", "sabina", "Customer service", Role.CLIENT_SUPERVISOR, hash);
        rootUser(bkash, "Farhan Kabir", "farhan", "Customer service", "nusrat", hash);
        rootUser(bkash, "Rumana Haque", "rumana", "Branch support", "sabina", hash);
        rootUser(bkash, "Jahid Karim", "jahid", "Uttara branch", "nusrat", null);
        person(bkash, "Imran Hossain", "imran", "IT support", Role.INTERNAL_SOLVER, hash);
        person(bkash, "Sharmin Sultana", "sharmin", "IT support", Role.INTERNAL_SOLVER, hash).setStatus(UserStatus.DEACTIVATED);
        person(bkash, "Tahmina Rahman", "tahmina", "Head office", Role.CLIENT_ADMIN, hash);

        Client abBank = client("ABBANK", "AB Bank", "Bank");
        person(abBank, "Rafiq Islam", "rafiq", "Head office", Role.CLIENT_ADMIN, hash);
        person(abBank, "Salma Khatun", "salma", "Operations", Role.CLIENT_SUPERVISOR, hash);
        rootUser(abBank, "Habib Ullah", "habib", "Gulshan branch", "salma", hash);

        // Without a PM, so the red mark can be seen.
        Client nodiBank = client("NODIBANK", "Nodi Bank", "Bank");
        person(nodiBank, "Shirin Akter", "shirin", "Head office", Role.CLIENT_ADMIN, hash);

        person(null, "Sadia Islam", "sadia", null, Role.ISSUE_ANALYZER, hash);
        person(null, "Lamia Noor", "lamia", null, Role.ISSUE_ANALYZER, hash);
        person(null, "Arif Chowdhury", "arif", null, Role.PROJECT_MANAGER, hash);
        person(null, "Shihab Uddin", "shihab", null, Role.PROJECT_MANAGER, hash);
        person(null, "Rakib Hasan", "rakib", null, Role.DEVELOPER, hash);
        person(null, "Mehedi Alam", "mehedi", null, Role.DEVELOPER, hash);
        person(null, "Tania Akter", "tania", null, Role.DEVELOPER, hash);
        person(null, "Sabbir Ahmed", "sabbir", null, Role.DEVELOPER, null);
        person(null, "Kamrul Hasan", "kamrul", null, Role.DATASOFT_ADMIN, hash);
        person(null, "Shamima Nasrin", "shamima", null, Role.OVERALL_ADMIN, hash);
        backups("nusrat", "sabina");
        backups("sadia", "lamia");
        backups("arif", "shihab");
        em.flush();

        team(bkash, "sadia", "arif", List.of("rakib", "mehedi", "tania"), "Loan repayment", "SMS service", "Agent app", "Branch portal");
        team(abBank, "sadia", "arif", List.of("tania", "sabbir"), "Statements", "Reports", "Cheque service");
        team(nodiBank, "lamia", null, List.of(), "Statements");
        for (Client client : List.of(bkash, abBank)) {
            clientProduct(client, "Office equipment", null);
        }
        log.info("Demo people are ready. Their password is in application-dev.yml");
    }

    private Client client(String code, String name, String kind) {
        Client client = new Client();
        client.setCode(code);
        client.setName(name);
        client.setBusinessType(kind);
        client.setContactEmail("info@example.com");
        em.persist(client);
        return client;
    }

    /** Without a hash, the person is invited but has no password yet. No email is sent. */
    private AppUser person(Client client, String name, String email, String department, Role role, String hash) {
        AppUser user = new AppUser();
        user.setClient(client);
        user.setFullName(name);
        user.setEmail(email + "@example.com");
        user.setDepartment(department);
        user.setRole(role);
        user.setPasswordHash(hash);
        user.setStatus(hash == null ? UserStatus.INVITED : UserStatus.ACTIVE);
        em.persist(user);
        people.put(email, user);
        return user;
    }

    private void rootUser(Client client, String name, String email, String department, String supervisor, String hash) {
        person(client, name, email, department, Role.ROOT_USER, hash).setSupervisor(people.get(supervisor));
    }

    private void backups(String one, String other) {
        people.get(one).setBackupUser(people.get(other));
        people.get(other).setBackupUser(people.get(one));
    }

    private ClientProduct clientProduct(Client client, String name, Product product) {
        ClientProduct row = new ClientProduct();
        row.setClient(client);
        row.setName(name);
        row.setProduct(product);
        em.persist(row);
        return row;
    }

    private void team(Client client, String analyzer, String pm, List<String> developers, String... covered) {
        jdbc.sql("INSERT INTO client_analyzer (client_id, analyzer_id, is_primary) VALUES (?, ?, TRUE)")
                .params(client.getId(), people.get(analyzer).getId()).update();
        ProjectTeam team = new ProjectTeam();
        team.setClient(client);
        team.setName(client.getName() + " team");
        team.setPm(pm == null ? null : people.get(pm));
        em.persist(team);
        em.flush();
        for (String developer : developers) {
            jdbc.sql("INSERT INTO team_member (team_id, developer_id) VALUES (?, ?)").params(team.getId(), people.get(developer).getId()).update();
        }
        for (String name : covered) {
            ClientProduct product = clientProduct(client, name, products.get(name));
            em.flush();
            jdbc.sql("INSERT INTO team_product (client_product_id, team_id, client_id) VALUES (?, ?, ?)")
                    .params(product.getId(), team.getId(), client.getId()).update();
        }
    }
}
