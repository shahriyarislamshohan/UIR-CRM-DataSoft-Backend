package com.datasoft.uir.client;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import com.datasoft.uir.client.ClientAdmin.Logo;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** UC3. */
@RestController
@RequestMapping("/api/v1")
public class ClientController {

    private final ClientAdmin admin;

    public ClientController(ClientAdmin admin) {
        this.admin = admin;
    }

    @GetMapping("/clients")
    PageResponse<ClientRow> clients(@RequestParam(required = false) String q, @Valid @ParameterObject PageQuery paging) {
        return admin.list(q, paging);
    }

    @PostMapping("/clients")
    ClientView addClient(@Me CurrentUser me, @Valid @RequestBody NewClientRequest request) {
        return admin.add(me, request);
    }

    @GetMapping("/clients/{id}")
    ClientView client(@PathVariable long id) {
        return admin.get(id);
    }

    @PutMapping("/clients/{id}")
    ClientView changeClient(@Me CurrentUser me, @PathVariable long id, @Valid @RequestBody ClientRequest request) {
        return admin.change(me, id, request);
    }

    @GetMapping("/clients/{id}/readiness")
    ReadinessView readiness(@PathVariable long id) {
        return admin.readiness(id);
    }

    @PostMapping("/clients/{id}/first-admin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void addFirstAdmin(@Me CurrentUser me, @PathVariable long id, @Valid @RequestBody FirstAdminRequest request) {
        admin.addFirstAdmin(me, id, request);
    }

    @PostMapping(path = "/clients/{id}/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void uploadLogo(@Me CurrentUser me, @PathVariable long id, @RequestPart MultipartFile file) {
        admin.saveLogo(me, id, file);
    }

    @GetMapping("/clients/{id}/logo")
    ResponseEntity<Resource> logo(@PathVariable long id) {
        Logo logo = admin.logo(id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(logo.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment").body(new ByteArrayResource(logo.bytes()));
    }

    @GetMapping("/products")
    PageResponse<ProductView> products(@Valid @ParameterObject PageQuery paging) {
        return admin.products(paging);
    }

    @PostMapping("/products")
    ProductView addProduct(@Me CurrentUser me, @Valid @RequestBody ProductRequest request) {
        return admin.addSupportedProduct(me, request.name());
    }

    @GetMapping("/clients/{id}/products")
    PageResponse<ClientProductView> clientProducts(@PathVariable long id, @Valid @ParameterObject PageQuery paging) {
        return admin.productsOf(id, paging);
    }

    @PostMapping("/clients/{id}/products")
    ClientProductView addClientProduct(@Me CurrentUser me, @PathVariable long id, @Valid @RequestBody ClientProductRequest request) {
        return admin.addProductTo(me, id, request);
    }

    @PutMapping("/clients/{id}/analyzers")
    ReadinessView setAnalyzers(@Me CurrentUser me, @PathVariable long id, @Valid @RequestBody AnalyzersRequest request) {
        return admin.setAnalyzers(me, id, request);
    }

    /**
     * One card. missing holds texts for the page, for example "an Analyzer". Names are only of people who can still log in.
     * openTickets counts only tickets that were sent to Datasoft.
     */
    record ClientRow(long id, @NotNull String code, @NotNull String name, String businessType, boolean active, boolean hasLogo, boolean ready, List<String> missing,
            List<String> products, List<String> administrators, List<String> analyzers, List<String> projectManagers, List<String> teams,
            int openTickets) {
    }

    record ClientView(long id, @NotNull String code, @NotNull String name, String businessType, String contactName, String contactEmail, String contactPhone,
            boolean active, boolean hasLogo) {
    }

    /** The three steps of the form. Without a code, UIR makes one from the name. ownItems are things that Datasoft does not support. */
    record NewClientRequest(@Size(max = 20) String code, @NotBlank @Size(max = 150) String name, @Size(max = 60) String businessType,
            @Size(max = 120) String contactName, @Email @Size(max = 190) String contactEmail, @Size(max = 30) String contactPhone,
            @Size(max = 100) List<@NotNull Long> productIds, @Size(max = 50) List<@NotBlank @Size(max = 150) String> ownItems,
            @Valid FirstAdminRequest firstAdmin) {
    }

    record ClientRequest(@NotBlank @Size(max = 20) String code, @NotBlank @Size(max = 150) String name, @Size(max = 60) String businessType,
            @Size(max = 120) String contactName, @Email @Size(max = 190) String contactEmail, @Size(max = 30) String contactPhone,
            @NotNull Boolean active) {
    }

    record LinkedPerson(long id, @NotNull String fullName) {
    }

    /** mainAnalyzer is null when there is none. */
    record ReadinessView(long clientId, @NotNull String clientName, boolean ready, List<String> missing, LinkedPerson mainAnalyzer,
            List<LinkedPerson> otherAnalyzers) {
    }

    record FirstAdminRequest(@NotBlank @Size(max = 120) String fullName, @NotBlank @Email @Size(max = 190) String email,
            @Size(max = 30) String phone) {
    }

    record ProductView(long id, @NotNull String name, boolean active) {
    }

    record ProductRequest(@NotBlank @Size(max = 150) String name) {
    }

    /** supported is false for things that Datasoft does not support, such as "Office equipment". */
    record ClientProductView(long id, @NotNull String name, Long productId, boolean supported, boolean active, String teamName) {
    }

    record ClientProductRequest(@NotBlank @Size(max = 150) String name, Long productId) {
    }

    record AnalyzersRequest(@NotNull Long primaryAnalyzerId, @NotNull List<@NotNull Long> otherAnalyzerIds) {
    }
}
