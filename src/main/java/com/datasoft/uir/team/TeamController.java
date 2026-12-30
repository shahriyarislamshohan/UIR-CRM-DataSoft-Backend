package com.datasoft.uir.team;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.user.UserStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC5 and UC14. */
@RestController
@RequestMapping("/api/v1")
public class TeamController {

    private final TeamAdmin admin;
    private final Workload workload;

    public TeamController(TeamAdmin admin, Workload workload) {
        this.admin = admin;
        this.workload = workload;
    }

    @GetMapping("/teams")
    PageResponse<TeamView> teams(@RequestParam(required = false) Long clientId, @Valid @ParameterObject PageQuery paging) {
        return admin.list(clientId, paging);
    }

    @PostMapping("/teams")
    TeamView addTeam(@Me CurrentUser me, @Valid @RequestBody TeamRequest request) {
        return admin.add(me, request);
    }

    @GetMapping("/teams/{id}")
    TeamView team(@PathVariable long id) {
        return admin.get(id);
    }

    @PutMapping("/teams/{id}")
    TeamView changeTeam(@Me CurrentUser me, @PathVariable long id, @Valid @RequestBody TeamRequest request) {
        return admin.change(me, id, request);
    }

    @GetMapping("/teams/{id}/workload")
    List<DeveloperWorkload> workload(@Me CurrentUser me, @PathVariable long id) {
        return workload.ofTeam(me, id);
    }

    /** worksFor has the client companies of a developer. */
    record TeamPerson(long id, @NotNull String fullName, @NotNull UserStatus status, String backupName, List<String> worksFor) {
    }

    /** analyzer is the main Analyzer of the client. pm is null without a PM, or when the PM is turned off. */
    record TeamView(long id, @NotNull String name, long clientId, @NotNull String clientName, TeamPerson analyzer, TeamPerson pm, List<TeamPerson> developers,
            List<TeamProductView> products, boolean active, long version) {
    }

    record TeamProductView(long clientProductId, @NotNull String name) {
    }

    /**
     * With analyzerId, this person becomes the main Analyzer of the client. For a change, expectedVersion is needed. Without
     * developerIds or clientProductIds, they stay as they are.
     */
    record TeamRequest(Long expectedVersion, @NotNull Long clientId, @NotBlank @Size(max = 120) String name, Long analyzerId, Long pmId, List<@NotNull Long> developerIds,
            List<@NotNull Long> clientProductIds, @NotNull Boolean active) {
    }

    /** Only for the PM of the team and the Overall Administrator. */
    public record DeveloperWorkload(long developerId, @NotNull String fullName, int openTickets, int late, boolean onLeave) {
    }
}
