package com.datasoft.uir.client;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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

/** UC3. Built in phase 3. */
@RestController
@RequestMapping("/api/v1")
public class ClientController {

    @GetMapping("/clients")
    PageResponse<ClientRow> clients(@RequestParam(required = false) String q, @Valid @ParameterObject PageQuery paging) {
        throw notBuiltYet();
    }

    @PostMapping("/clients")
    ClientView addClient(@Valid @RequestBody ClientRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/clients/{id}")
    ClientView client(@PathVariable long id) {
        throw notBuiltYet();
    }

    @PutMapping("/clients/{id}")
    ClientView changeClient(@PathVariable long id, @Valid @RequestBody ClientRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/clients/{id}/readiness")
    ReadinessView readiness(@PathVariable long id) {
        throw notBuiltYet();
    }

    @PostMapping("/clients/{id}/first-admin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void addFirstAdmin(@PathVariable long id, @Valid @RequestBody FirstAdminRequest request) {
        throw notBuiltYet();
    }

    @PostMapping(path = "/clients/{id}/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void uploadLogo(@PathVariable long id, @RequestPart MultipartFile file) {
        throw notBuiltYet();
    }

    @GetMapping("/products")
    PageResponse<ProductView> products(@Valid @ParameterObject PageQuery paging) {
        throw notBuiltYet();
    }

    @PostMapping("/products")
    ProductView addProduct(@Valid @RequestBody ProductRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/clients/{id}/products")
    PageResponse<ClientProductView> clientProducts(@PathVariable long id, @Valid @ParameterObject PageQuery paging) {
        throw notBuiltYet();
    }

    @PostMapping("/clients/{id}/products")
    ClientProductView addClientProduct(@PathVariable long id, @Valid @RequestBody ClientProductRequest request) {
        throw notBuiltYet();
    }

    @PutMapping("/clients/{id}/analyzers")
    ReadinessView setAnalyzers(@PathVariable long id, @Valid @RequestBody AnalyzersRequest request) {
        throw notBuiltYet();
    }

    record ClientRow(long id, String code, String name, String businessType, boolean active, boolean ready, List<String> missing) {
    }

    record ClientView(long id, String code, String name, String businessType, String contactName, String contactEmail, String contactPhone,
            boolean active, boolean hasLogo) {
    }

    record ClientRequest(@NotBlank @Size(max = 20) String code, @NotBlank @Size(max = 150) String name, @Size(max = 60) String businessType,
            @Size(max = 120) String contactName, @Email @Size(max = 190) String contactEmail, @Size(max = 30) String contactPhone,
            @NotNull Boolean active) {
    }

    /** missing holds texts for the page, for example "No main Analyzer". */
    record ReadinessView(boolean ready, List<String> missing) {
    }

    record FirstAdminRequest(@NotBlank @Size(max = 120) String fullName, @NotBlank @Email @Size(max = 190) String email,
            @Size(max = 30) String phone) {
    }

    record ProductView(long id, String name, boolean active) {
    }

    record ProductRequest(@NotBlank @Size(max = 150) String name) {
    }

    /** supported is false for things that Datasoft does not support, such as "Office equipment". */
    record ClientProductView(long id, String name, Long productId, boolean supported, boolean active, String teamName) {
    }

    record ClientProductRequest(@NotBlank @Size(max = 150) String name, Long productId) {
    }

    record AnalyzersRequest(@NotNull Long primaryAnalyzerId, @NotNull List<@NotNull Long> otherAnalyzerIds) {
    }
}
