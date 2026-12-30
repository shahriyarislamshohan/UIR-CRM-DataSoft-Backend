package com.datasoft.uir.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Reads the person of the session from the database for every request. So a person who is turned off is out at once,
 * and a new role or permission works at once. A login that was still running during a password change is out too.
 */
public class ActiveUserFilter extends OncePerRequestFilter {

    private final CurrentUserService users;
    private final Sessions sessions;

    public ActiveUserFilter(CurrentUserService users, Sessions sessions) {
        this.users = users;
        this.sessions = sessions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication login = SecurityContextHolder.getContext().getAuthentication();
        if (login != null && login.getPrincipal() instanceof CurrentUser old) {
            Optional<CurrentUser> now = users.load(old.id())
                    .filter(current -> current.passwordMark().equals(old.passwordMark()));
            if (now.isPresent()) {
                SecurityContextHolder.setContext(Sessions.context(now.get()));
            } else {
                sessions.end(request);
            }
        }
        chain.doFilter(request, response);
    }
}
