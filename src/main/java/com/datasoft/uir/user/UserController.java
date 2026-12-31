package com.datasoft.uir.user;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.ticket.OpenWork.OpenTicket;
import com.datasoft.uir.ticket.OpenWork.OpenTicketsOfPm;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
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

/** UC4 and UC5. Which people someone may see and change is decided in UserAdmin. */
@RestController
@RequestMapping("/api/v1")
public class UserController {

    private final UserAdmin admin;
    private final UserImport list;

    public UserController(UserAdmin admin, UserImport list) {
        this.admin = admin;
        this.list = list;
    }

    @GetMapping("/users")
    PageResponse<UserView> users(
            @Me CurrentUser me,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Role role,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(required = false) Long clientId,
            @Valid @ParameterObject PageQuery paging) {
        return admin.list(me, q, role, status, clientId, paging);
    }

    @PostMapping("/users")
    UserView addUser(@Me CurrentUser me, @Valid @RequestBody NewUserRequest request) {
        return admin.add(me, request);
    }

    @PutMapping("/users/{id}")
    UserView changeUser(@Me CurrentUser me, @PathVariable long id, @Valid @RequestBody ChangeUserRequest request) {
        return admin.change(me, id, request);
    }

    @PostMapping("/users/{id}/resend-invite")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resendInvite(@Me CurrentUser me, @PathVariable long id) {
        admin.resendInvite(me, id);
    }

    @GetMapping("/users/{id}/deactivation-check")
    DeactivationCheck deactivationCheck(@Me CurrentUser me, @PathVariable long id) {
        return admin.check(me, id);
    }

    @PostMapping("/users/{id}/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deactivate(@Me CurrentUser me, @PathVariable long id, @Valid @RequestBody DeactivateRequest request) {
        admin.deactivate(me, id, request.takeOverUserId());
    }

    /** Turns an account on again. A person without a password gets a new invitation. */
    @PostMapping("/users/{id}/activate")
    UserView activate(@Me CurrentUser me, @PathVariable long id) {
        return admin.activate(me, id);
    }

    @GetMapping("/users/import/template")
    ResponseEntity<Resource> importTemplate(@Me CurrentUser me) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("uir-members.xlsx").build().toString())
                .body(new ByteArrayResource(list.template(me)));
    }

    /** clientId is only for the Overall Administrator, who chooses a company or null for Datasoft. For all others it is not used. */
    @PostMapping(path = "/users/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ImportResult importUsers(@Me CurrentUser me, @RequestPart MultipartFile file, @RequestParam(required = false) boolean dryRun,
            @RequestParam(required = false) Long clientId) {
        return list.run(me, file, clientId, dryRun);
    }

    @PutMapping("/users/{id}/backup")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setBackup(@Me CurrentUser me, @PathVariable long id, @Valid @RequestBody BackupRequest request) {
        admin.setBackup(me, id, request.backupUserId());
    }

    @PutMapping("/users/{id}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setLeave(@Me CurrentUser me, @PathVariable long id, @Valid @RequestBody LeaveRequest request) {
        admin.setLeave(me, id, request.periods());
    }

    /** The own data. Everything that others decide, for example the role, is only for reading. */
    @GetMapping("/me/profile")
    ProfileView profile(@Me CurrentUser me) {
        return admin.profile(me);
    }

    @PutMapping("/me/profile")
    ProfileView changeProfile(@Me CurrentUser me, @Valid @RequestBody ChangeProfileRequest request) {
        return admin.changeProfile(me, request.phone());
    }

    /** backupName is always null for a developer, who may not learn the names of other developers. */
    record ProfileView(long id, @NotNull String fullName, @NotNull String email, String phone, String department, @NotNull Role role, @NotNull String roleLabel,
            String clientName, String supervisorName, String backupName, @NotNull List<LeavePeriod> leave, @NotNull List<String> worksFor, Instant lastLoginAt) {
    }

    record ChangeProfileRequest(@Size(max = 30) @Pattern(regexp = "[0-9+() ./-]*", message = "Please write only numbers, spaces and + ( ) . / -") String phone) {
    }

    /**
     * worksFor has the client companies of a Datasoft person. mayTurnOff is false for the own account and for the last
     * Overall Administrator.
     */
    record UserView(long id, @NotNull String fullName, @NotNull String email, String phone, String department, @NotNull Role role, @NotNull String roleLabel,
            @NotNull UserStatus status, Long clientId, String clientName, Long supervisorId, String supervisorName, Long backupUserId, String backupName,
            List<LeavePeriod> leave, List<String> worksFor, int teamsLed, boolean mayTurnOff, Instant lastLoginAt, long version) {
    }

    /** clientId is only for the Overall Administrator. For a client user, UIR takes the own company. */
    public record NewUserRequest(@NotBlank @Size(max = 120) String fullName, @NotBlank @Email @Size(max = 190) String email,
            @Size(max = 30) String phone, @Size(max = 120) String department, @NotNull Role role, Long clientId, Long supervisorId,
            Long backupUserId, @Size(max = 50) List<@NotNull @Valid LeavePeriod> leave) {
    }

    /** Without leave, the leave days stay as they are. backupUserId null takes the backup away. */
    record ChangeUserRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 120) String fullName, @Size(max = 30) String phone,
            @Size(max = 120) String department, @NotNull Role role, Long supervisorId, Long backupUserId,
            @Size(max = 50) List<@NotNull @Valid LeavePeriod> leave) {
    }

    record PersonOption(long id, @NotNull String fullName) {
    }

    /**
     * For a developer there are only numbers, never titles: byPm is filled and tickets is empty. For the others, tickets has
     * the first few. rootUsers are the people who send their tickets to this supervisor.
     */
    record DeactivationCheck(int openTickets, int rootUsers, boolean takeOverNeeded, List<PersonOption> possibleTakeOver,
            List<OpenTicketsOfPm> byPm, List<OpenTicket> tickets) {
    }

    record DeactivateRequest(Long takeOverUserId) {
    }

    record ImportResult(int ready, int invited, List<ImportRow> rows) {
    }

    /** problem is null when the row is ready. */
    record ImportRow(int rowNumber, @NotNull String fullName, @NotNull String email, @NotNull String department, @NotNull String role, String problem) {
    }

    record BackupRequest(Long backupUserId) {
    }

    public record LeavePeriod(@NotNull LocalDate startDate, @NotNull LocalDate endDate) {
    }

    record LeaveRequest(@NotNull @Size(max = 50) List<@NotNull @Valid LeavePeriod> periods) {
    }
}
