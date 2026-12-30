package com.datasoft.uir.ticket.domain;

import com.datasoft.uir.user.Role;

/** Who did a step in the history: a role of a user, or UIR itself (for example, automatic closing). */
public enum ActorRole {
    ROOT_USER,
    CLIENT_SUPERVISOR,
    INTERNAL_SOLVER,
    CLIENT_ADMIN,
    ISSUE_ANALYZER,
    PROJECT_MANAGER,
    DEVELOPER,
    DATASOFT_ADMIN,
    OVERALL_ADMIN,
    SYSTEM;

    public static ActorRole of(Role role) {
        return valueOf(role.name());
    }
}
