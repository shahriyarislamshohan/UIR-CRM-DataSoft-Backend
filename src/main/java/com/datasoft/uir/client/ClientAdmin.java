package com.datasoft.uir.client;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.client.ClientController.AnalyzersRequest;
import com.datasoft.uir.client.ClientController.ClientProductRequest;
import com.datasoft.uir.client.ClientController.ClientProductView;
import com.datasoft.uir.client.ClientController.ClientRequest;
import com.datasoft.uir.client.ClientController.ClientRow;
import com.datasoft.uir.client.ClientController.ClientView;
import com.datasoft.uir.client.ClientController.FirstAdminRequest;
import com.datasoft.uir.client.ClientController.LinkedPerson;
import com.datasoft.uir.client.ClientController.NewClientRequest;
import com.datasoft.uir.client.ClientController.ProductView;
import com.datasoft.uir.client.ClientController.ReadinessView;
import com.datasoft.uir.common.audit.AuditLogService;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.file.FileStore;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserAdmin;
import com.datasoft.uir.user.UserController.NewUserRequest;
import com.datasoft.uir.user.UserStatus;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import org.apache.tika.Tika;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Client companies, their products and who at Datasoft works for them (UC3). */
@Service
@Transactional
public class ClientAdmin {

    private static final long LOGO_BYTES = 1_000_000;

    private final ClientRepository clients;
    private final ProductRepository products;
    private final ClientProductRepository clientProducts;
    private final ClientAnalyzerRepository analyzers;
    private final AppUserRepository users;
    private final UserAdmin userAdmin;
    private final Readiness readiness;
    private final FileStore files;
    private final AuditLogService audit;
    private final JdbcClient jdbc;
    private final Tika tika = new Tika();

    public ClientAdmin(ClientRepository clients, ProductRepository products, ClientProductRepository clientProducts,
            ClientAnalyzerRepository analyzers, AppUserRepository users, UserAdmin userAdmin, Readiness readiness, FileStore files,
            AuditLogService audit, JdbcClient jdbc) {
        this.clients = clients;
        this.products = products;
        this.clientProducts = clientProducts;
        this.analyzers = analyzers;
        this.users = users;
        this.userAdmin = userAdmin;
        this.readiness = readiness;
        this.files = files;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    // ---- clients

    /** Names and numbers for the cards. A client can have more than one PM and team, so they are lists. */
    private record CardPart(long clientId, String kind, String name) {
    }

    @Transactional(readOnly = true)
    public PageResponse<ClientRow> list(String q, PageQuery paging) {
        String text = "%" + (q == null ? "" : q.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_")) + "%";
        Page<Client> page = clients.search(text, paging.toPageable(Sort.by("name", "id")));
        List<Long> ids = page.map(Client::getId).getContent();
        Map<Long, List<String>> missing = readiness.missing(ids);
        Map<String, List<String>> parts = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("""
                    SELECT client_id, 'PRODUCT' AS kind, name FROM client_product WHERE active AND product_id IS NOT NULL AND client_id IN (:ids)
                    UNION SELECT client_id, 'ADMIN', full_name FROM app_user WHERE role = 'CLIENT_ADMIN' AND status <> 'DEACTIVATED' AND client_id IN (:ids)
                    UNION SELECT a.client_id, 'ANALYZER', u.full_name FROM client_analyzer a JOIN app_user u ON u.id = a.analyzer_id
                      WHERE a.is_primary AND u.status <> 'DEACTIVATED' AND a.client_id IN (:ids)
                    UNION SELECT t.client_id, 'PM', u.full_name FROM project_team t JOIN app_user u ON u.id = t.pm_id
                      WHERE t.active AND u.status <> 'DEACTIVATED' AND t.client_id IN (:ids)
                    UNION SELECT client_id, 'TEAM', name FROM project_team WHERE active AND client_id IN (:ids)
                    ORDER BY name""").param("ids", ids).query(CardPart.class).list()
                    .forEach(part -> parts.computeIfAbsent(part.clientId() + part.kind(), key -> new ArrayList<>()).add(part.name()));
        }
        Map<Long, Integer> open = new HashMap<>();
        if (!ids.isEmpty()) {
            // Only tickets that Datasoft knows. The others are private to the client (4.2, rule 4).
            jdbc.sql("""
                    SELECT client_id, COUNT(*) AS number FROM ticket
                    WHERE status <> 'CLOSED' AND sent_to_datasoft_at IS NOT NULL AND client_id IN (:ids) GROUP BY client_id""")
                    .param("ids", ids).query(row -> {
                        open.put(row.getLong("client_id"), row.getInt("number"));
                    });
        }
        return PageResponse.of(page, client -> {
            Function<String, List<String>> of = kind -> parts.getOrDefault(client.getId() + kind, List.of());
            return new ClientRow(client.getId(), client.getCode(), client.getName(), client.getBusinessType(), client.isActive(),
                    client.getLogoKey() != null, missing.get(client.getId()).isEmpty(), missing.get(client.getId()), of.apply("PRODUCT"),
                    of.apply("ADMIN"), of.apply("ANALYZER"), of.apply("PM"), of.apply("TEAM"), open.getOrDefault(client.getId(), 0));
        });
    }

    @Transactional(readOnly = true)
    public ClientView get(long id) {
        return view(find(id));
    }

    /** All three steps of the form at once, so there is never a client without products or without its administrator. */
    public ClientView add(CurrentUser me, NewClientRequest request) {
        String name = request.name().strip();
        if (clients.existsByName(name)) {
            throw broken("There is a client with this name already.");
        }
        Client client = new Client();
        client.setCode(request.code() == null || request.code().isBlank() ? codeFrom(name) : request.code().strip());
        client.setName(name);
        client.setBusinessType(blankToNull(request.businessType()));
        client.setContactName(blankToNull(request.contactName()));
        client.setContactEmail(blankToNull(request.contactEmail()));
        client.setContactPhone(blankToNull(request.contactPhone()));
        clients.saveAndFlush(client);
        for (Long productId : new TreeSet<>(request.productIds() == null ? List.of() : request.productIds())) {
            addProduct(client, null, productId);
        }
        for (String own : request.ownItems() == null ? List.<String>of() : request.ownItems()) {
            addProduct(client, own, null);
        }
        audit.record(me, client.getId(), "CLIENT_ADDED", "client", client.getId(), Map.of("name", name));
        if (request.firstAdmin() != null) {
            addFirstAdmin(me, client.getId(), request.firstAdmin());
        }
        return view(client);
    }

    private String codeFrom(String name) {
        String letters = name.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        String start = letters.isEmpty() ? "CLIENT" : letters.substring(0, Math.min(letters.length(), 14));
        String code = start;
        for (int i = 2; clients.existsByCode(code); i++) {
            code = start + "-" + i;
        }
        return code;
    }

    public ClientView change(CurrentUser me, long id, ClientRequest request) {
        Client client = clients.lockById(id).orElseThrow(ClientAdmin::notFound);
        Map<String, Object> before = summary(client);
        client.setCode(request.code().strip());
        client.setName(request.name().strip());
        client.setBusinessType(blankToNull(request.businessType()));
        client.setContactName(blankToNull(request.contactName()));
        client.setContactEmail(blankToNull(request.contactEmail()));
        client.setContactPhone(blankToNull(request.contactPhone()));
        client.setActive(request.active());
        clients.flush();
        audit.recordChange(me, id, "CLIENT_CHANGED", "client", id, before, summary(client));
        return view(client);
    }

    public void addFirstAdmin(CurrentUser me, long id, FirstAdminRequest request) {
        clients.lockById(id).orElseThrow(ClientAdmin::notFound);
        if (users.existsByClientIdAndRoleAndStatusNot(id, Role.CLIENT_ADMIN, UserStatus.DEACTIVATED)) {
            throw broken("This client has a Client Administrator already.");
        }
        userAdmin.invite(me, new NewUserRequest(request.fullName(), request.email(), request.phone(), null, Role.CLIENT_ADMIN, id, null, null, null));
    }

    private Client find(long id) {
        return clients.findById(id).orElseThrow(ClientAdmin::notFound);
    }

    private static ClientView view(Client client) {
        return new ClientView(client.getId(), client.getCode(), client.getName(), client.getBusinessType(), client.getContactName(),
                client.getContactEmail(), client.getContactPhone(), client.isActive(), client.getLogoKey() != null);
    }

    private static Map<String, Object> summary(Client client) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("code", client.getCode());
        values.put("name", client.getName());
        values.put("businessType", client.getBusinessType());
        values.put("contactName", client.getContactName());
        values.put("contactEmail", client.getContactEmail());
        values.put("contactPhone", client.getContactPhone());
        values.put("active", client.isActive());
        return values;
    }

    // ---- logo

    public record Logo(String contentType, byte[] bytes) {
    }

    public void saveLogo(CurrentUser me, long id, MultipartFile file) {
        Client client = clients.lockById(id).orElseThrow(ClientAdmin::notFound);
        byte[] bytes;
        try {
            bytes = file.getSize() > LOGO_BYTES ? null : file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (bytes == null) {
            throw new ApiException(ErrorCode.FILE_TOO_LARGE, "Please choose a logo below 1 MB.");
        }
        if (!isPicture(tika.detect(bytes))) {
            throw new ApiException(ErrorCode.UNSUPPORTED_TYPE, "The logo must be a PNG or JPG picture.");
        }
        String old = client.getLogoKey();
        client.setLogoKey(files.save(bytes));
        audit.record(me, id, "CLIENT_LOGO_CHANGED", "client", id, null);
        files.deleteAfterCommit(old);
    }

    @Transactional(readOnly = true)
    public Logo logo(long id) {
        String key = find(id).getLogoKey();
        if (key == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "This client has no logo.");
        }
        byte[] bytes = files.read(key);
        return new Logo(tika.detect(bytes), bytes);
    }

    private static boolean isPicture(String type) {
        return type.equals("image/png") || type.equals("image/jpeg");
    }

    // ---- products

    @Transactional(readOnly = true)
    public PageResponse<ProductView> products(PageQuery paging) {
        return PageResponse.of(products.findAll(paging.toPageable(Sort.by("name"))), row -> new ProductView(row.getId(), row.getName(), row.isActive()));
    }

    public ProductView addSupportedProduct(CurrentUser me, String name) {
        if (products.existsByName(name.strip())) {
            throw broken("There is a product with this name already.");
        }
        Product product = new Product();
        product.setName(name.strip());
        products.save(product);
        audit.record(me, null, "PRODUCT_ADDED", "product", product.getId(), Map.of("name", product.getName()));
        return new ProductView(product.getId(), product.getName(), product.isActive());
    }

    @Transactional(readOnly = true)
    public PageResponse<ClientProductView> productsOf(long clientId, PageQuery paging) {
        find(clientId);
        Map<Long, String> teams = new HashMap<>();
        jdbc.sql("SELECT x.client_product_id, t.name FROM team_product x JOIN project_team t ON t.id = x.team_id WHERE t.active AND x.client_id = ?")
                .param(clientId).query(row -> {
                    teams.put(row.getLong(1), row.getString(2));
                });
        List<ClientProductView> all = clientProducts.ofClient(clientId).stream().map(row -> view(row, teams.get(row.getId()))).toList();
        int from = Math.min(paging.page() * paging.size(), all.size());
        return new PageResponse<>(all.subList(from, Math.min(from + paging.size(), all.size())), paging.page(), paging.size(), all.size());
    }

    public ClientProductView addProductTo(CurrentUser me, long clientId, ClientProductRequest request) {
        Client client = clients.lockById(clientId).orElseThrow(ClientAdmin::notFound);
        ClientProduct row = addProduct(client, request.name(), request.productId());
        audit.record(me, clientId, "CLIENT_PRODUCT_ADDED", "client_product", row.getId(), Map.of("name", row.getName()));
        return view(row, null);
    }

    /** name can be null for a supported product. Then it has the name of the product. */
    private ClientProduct addProduct(Client client, String name, Long productId) {
        Product product = productId == null ? null
                : products.findById(productId).filter(Product::isActive).orElseThrow(() -> broken("Please choose a product from the list."));
        ClientProduct row = new ClientProduct();
        row.setClient(client);
        row.setProduct(product);
        row.setName(name == null ? product.getName() : name.strip());
        if (clientProducts.ofClient(client.getId()).stream().anyMatch(other -> other.getName().equalsIgnoreCase(row.getName()))) {
            throw broken("This client has \"" + row.getName() + "\" already.");
        }
        return clientProducts.saveAndFlush(row);
    }

    private static ClientProductView view(ClientProduct row, String team) {
        return new ClientProductView(row.getId(), row.getName(), row.getProduct() == null ? null : row.getProduct().getId(), row.getProduct() != null,
                row.isActive(), team);
    }

    // ---- Analyzers

    @Transactional(readOnly = true)
    public ReadinessView readiness(long id) {
        Client client = find(id);
        List<String> missing = readiness.missing(List.of(id)).get(id);
        return new ReadinessView(id, client.getName(), missing.isEmpty(), missing,
                analyzers.ofClient(id, true).stream().map(ClientAdmin::person).findFirst().orElse(null),
                analyzers.ofClient(id, false).stream().map(ClientAdmin::person).toList());
    }

    private static LinkedPerson person(AppUser user) {
        return new LinkedPerson(user.getId(), user.getFullName());
    }

    public ReadinessView setAnalyzers(CurrentUser me, long id, AnalyzersRequest request) {
        clients.lockById(id).orElseThrow(ClientAdmin::notFound);
        link(me, id, request.primaryAnalyzerId(), request.otherAnalyzerIds());
        return readiness(id);
    }

    /** Only the main Analyzer changes. The others stay, and the old one is one of them. The client must be locked. */
    public void setMainAnalyzer(CurrentUser me, long clientId, long analyzerId) {
        List<Long> main = analyzers.ofClient(clientId, true).stream().map(AppUser::getId).toList();
        if (!main.equals(List.of(analyzerId))) {
            List<Long> others = new ArrayList<>(main);
            analyzers.ofClient(clientId, false).forEach(user -> others.add(user.getId()));
            link(me, clientId, analyzerId, others);
        }
    }

    private void link(CurrentUser me, long clientId, long mainId, List<Long> otherIds) {
        Map<String, Object> before = analyzerNames(clientId);
        TreeSet<Long> others = new TreeSet<>(otherIds);
        others.remove(mainId);
        analyzers.deleteOf(clientId);
        saveAnalyzer(clientId, mainId, true);
        others.forEach(other -> saveAnalyzer(clientId, other, false));
        analyzers.flush();
        audit.recordChange(me, clientId, "ANALYZERS_CHANGED", "client", clientId, before, analyzerNames(clientId));
    }

    private Map<String, Object> analyzerNames(long clientId) {
        return Map.of("main", analyzers.ofClient(clientId, true).stream().map(AppUser::getFullName).toList(),
                "others", analyzers.ofClient(clientId, false).stream().map(AppUser::getFullName).toList());
    }

    private void saveAnalyzer(long clientId, long analyzerId, boolean main) {
        if (users.findById(analyzerId).filter(user -> user.getRole() == Role.ISSUE_ANALYZER && user.getStatus() != UserStatus.DEACTIVATED).isEmpty()) {
            throw broken("Please choose an active Issue Analyzer.");
        }
        jdbc.sql("INSERT INTO client_analyzer (client_id, analyzer_id, is_primary) VALUES (?, ?, ?)").params(clientId, analyzerId, main).update();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    private static ApiException broken(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "This client does not exist.");
    }
}
