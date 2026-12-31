package com.datasoft.uir.auth;

import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.stereotype.Component;

/** Starts and ends login sessions. */
@Component
public class Sessions {

    private final HttpSessionSecurityContextRepository contexts = new HttpSessionSecurityContextRepository();
    private final FindByIndexNameSessionRepository<?> saved;
    private final SettingsService settings;
    private final CsrfTokenRepository csrf;

    public Sessions(FindByIndexNameSessionRepository<?> saved, SettingsService settings, CsrfTokenRepository csrf) {
        this.saved = saved;
        this.settings = settings;
        this.csrf = csrf;
    }

    /** Always a new session with a new id, so an id that someone knew before the login is useless. */
    public void start(CurrentUser user, HttpServletRequest request, HttpServletResponse response) {
        end(request);
        csrf.saveToken(null, request, response);
        request.getSession(true).setMaxInactiveInterval(settings.number(Setting.SESSION_IDLE_MINUTES) * 60);
        SecurityContext context = context(user);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
    }

    public void logOut(HttpServletRequest request, HttpServletResponse response) {
        end(request);
        csrf.saveToken(null, request, response);
    }

    void end(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    /** On every computer and phone. */
    public void endAll(long userId) {
        saved.findByPrincipalName(Long.toString(userId)).keySet().forEach(saved::deleteById);
    }

    /** On every other computer and phone. The session of this request stays. */
    public void endOthers(long userId, HttpServletRequest request) {
        String own = request.getSession().getId();
        saved.findByPrincipalName(Long.toString(userId)).keySet().stream().filter(id -> !id.equals(own)).forEach(saved::deleteById);
    }

    static SecurityContext context(CurrentUser user) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null,
                AuthorityUtils.createAuthorityList(user.permissions())));
        return context;
    }
}
