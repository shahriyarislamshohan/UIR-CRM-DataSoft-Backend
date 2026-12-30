package com.datasoft.uir.user;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.core.io.Resource;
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

/** UC4 and UC5. Built in phase 3. */
@RestController
@RequestMapping("/api/v1")
public class UserController {

    @GetMapping("/users")
    PageResponse<UserView> users(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Role role,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(required = false) Long clientId,
            @Valid @ParameterObject PageQuery paging) {
        throw notBuiltYet();
    }

    @PostMapping("/users")
    UserView addUser(@Valid @RequestBody NewUserRequest request) {
        throw notBuiltYet();
    }

    @PutMapping("/users/{id}")
    UserView changeUser(@PathVariable long id, @Valid @RequestBody ChangeUserRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/users/{id}/resend-invite")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resendInvite(@PathVariable long id) {
        throw notBuiltYet();
    }

    @GetMapping("/users/{id}/deactivation-check")
    DeactivationCheck deactivationCheck(@PathVariable long id) {
        throw notBuiltYet();
    }

    @PostMapping("/users/{id}/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deactivate(@PathVariable long id, @Valid @RequestBody DeactivateRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/users/import/template")
    ResponseEntity<Resource> importTemplate() {
        throw notBuiltYet();
    }

    @PostMapping(path = "/users/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ImportResult importUsers(@RequestPart MultipartFile file, @RequestParam(required = false) boolean dryRun) {
        throw notBuiltYet();
    }

    @PutMapping("/users/{id}/backup")
    UserView setBackup(@PathVariable long id, @Valid @RequestBody BackupRequest request) {
        throw notBuiltYet();
    }

    @PutMapping("/users/{id}/leave")
    UserView setLeave(@PathVariable long id, @Valid @RequestBody LeaveRequest request) {
        throw notBuiltYet();
    }

    record UserView(long id, String fullName, String email, String phone, String department, Role role, UserStatus status, Long clientId,
            String clientName, Long supervisorId, String supervisorName, Long backupUserId, String backupName, List<LeavePeriod> leave,
            Instant lastLoginAt, long version) {
    }

    record NewUserRequest(@NotBlank @Size(max = 120) String fullName, @NotBlank @Email @Size(max = 190) String email,
            @Size(max = 30) String phone, @Size(max = 120) String department, @NotNull Role role, Long clientId, Long supervisorId) {
    }

    record ChangeUserRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 120) String fullName, @Size(max = 30) String phone,
            @Size(max = 120) String department, @NotNull Role role, Long supervisorId) {
    }

    record PersonOption(long id, String fullName) {
    }

    /** Never holds ticket titles: the Datasoft Administrator may see only the number for a developer. */
    record DeactivationCheck(int openTickets, boolean takeOverNeeded, List<PersonOption> possibleTakeOver, List<OpenTicketsOfPm> byPm) {
    }

    record OpenTicketsOfPm(String pmName, int openTickets) {
    }

    record DeactivateRequest(Long takeOverUserId) {
    }

    record ImportResult(int ready, int invited, List<ImportRow> rows) {
    }

    /** problem is null when the row is ready. */
    record ImportRow(int rowNumber, String fullName, String email, String role, String problem) {
    }

    record BackupRequest(Long backupUserId) {
    }

    record LeavePeriod(@NotNull LocalDate startDate, @NotNull LocalDate endDate) {
    }

    record LeaveRequest(@NotNull @Size(max = 50) List<@NotNull @Valid LeavePeriod> periods) {
    }
}
