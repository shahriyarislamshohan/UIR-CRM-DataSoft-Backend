package com.datasoft.uir.team;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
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

/** UC5 and UC14. Built in phases 3 and 6. */
@RestController
@RequestMapping("/api/v1")
public class TeamController {

    @GetMapping("/teams")
    PageResponse<TeamView> teams(@RequestParam(required = false) Long clientId, @Valid @ParameterObject PageQuery paging) {
        throw notBuiltYet();
    }

    @PostMapping("/teams")
    TeamView addTeam(@Valid @RequestBody TeamRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/teams/{id}")
    TeamView team(@PathVariable long id) {
        throw notBuiltYet();
    }

    @PutMapping("/teams/{id}")
    TeamView changeTeam(@PathVariable long id, @Valid @RequestBody TeamRequest request) {
        throw notBuiltYet();
    }

    @GetMapping("/teams/{id}/workload")
    List<DeveloperWorkload> workload(@PathVariable long id) {
        throw notBuiltYet();
    }

    record Person(long id, String fullName) {
    }

    record TeamView(long id, String name, long clientId, String clientName, Person pm, List<Person> developers, List<TeamProductView> products,
            boolean active) {
    }

    record TeamProductView(long clientProductId, String name) {
    }

    record TeamRequest(@NotNull Long clientId, @NotBlank @Size(max = 120) String name, Long pmId, @NotNull List<@NotNull Long> developerIds,
            @NotNull List<@NotNull Long> clientProductIds, @NotNull Boolean active) {
    }

    /** Only for the PM of the team and the Overall Administrator. */
    record DeveloperWorkload(long developerId, String fullName, int openTickets, int late, boolean onLeave) {
    }
}
