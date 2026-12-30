package com.datasoft.uir.auth;

import com.datasoft.uir.user.Role;
import java.io.Serializable;
import java.security.Principal;
import java.util.List;

/**
 * The person of this request. Read from the database again for every request (ActiveUserFilter).
 *
 * @param clientId the company, or null for Datasoft people. Always use this one, never a company from the request
 * @param passwordMark changes with the password. A session with an old mark is over (ActiveUserFilter)
 */
public record CurrentUser(long id, Role role, Long clientId, List<String> permissions, String passwordMark) implements Principal, Serializable {

    /** Saved with the session, so all sessions of a person can be found. */
    @Override
    public String getName() {
        return Long.toString(id);
    }
}
