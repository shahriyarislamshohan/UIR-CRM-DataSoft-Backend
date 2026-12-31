package com.datasoft.uir.config;

import com.datasoft.uir.auth.ActiveUserFilter;
import com.datasoft.uir.auth.CurrentUserService;
import com.datasoft.uir.auth.Sessions;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, CsrfTokenRepository csrfTokens, CurrentUserService users, Sessions sessions,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) throws Exception {
        return http
                .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokens))
                .headers(headers -> headers.contentSecurityPolicy(policy -> policy.policyDirectives("default-src 'none'; frame-ancestors 'none'")))
                .addFilterBefore(new ActiveUserFilter(users, sessions), AnonymousAuthenticationFilter.class)
                // Without this, every refused request saves a session row in the database.
                .requestCache(cache -> cache.disable())
                // Errors found here get the same format as all others (ApiErrorHandler).
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint((request, response, error) -> errors.resolveException(request, response, null, error))
                        .accessDeniedHandler((request, response, error) -> errors.resolveException(request, response, null, error)))
                .authorizeHttpRequests(requests -> requests
                        // Only Tomcat can do this, after an error (ErrorPage). A user who asks for /error is refused.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/csrf", "/api/v1/auth/tokens/{token}").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/verify", "/api/v1/auth/resend",
                                "/api/v1/auth/forgot-password", "/api/v1/auth/tokens/{token}/password", "/api/v1/auth/tokens/{token}/renew").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/me").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/logout").authenticated()
                        // Always the person of the session. There is no id in the address.
                        .requestMatchers(HttpMethod.GET, "/api/v1/me/profile").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/me/profile", "/api/v1/me/password").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/me/logout-others").authenticated()
                        .requestMatchers("/api/v1/ticket-form", "/api/v1/ticket-drafts", "/api/v1/ticket-drafts/{id}",
                                "/api/v1/tickets/similar").hasAuthority("TICKET_CREATE")
                        .requestMatchers(HttpMethod.POST, "/api/v1/tickets").hasAuthority("TICKET_CREATE")
                        // Who sees which ticket is decided in TicketAccess, and who may do what in ActionRules.
                        .requestMatchers(HttpMethod.GET, "/api/v1/tickets/{ticketNo}/history").hasAuthority("HISTORY_VIEW")
                        .requestMatchers(HttpMethod.GET, "/api/v1/tickets", "/api/v1/tickets/{ticketNo}",
                                "/api/v1/tickets/{ticketNo}/tracking", "/api/v1/tickets/{ticketNo}/choices",
                                "/api/v1/tickets/{ticketNo}/datasoft-preview", "/api/v1/tickets/{ticketNo}/route-suggestion",
                                "/api/v1/tickets/{ticketNo}/deadline-suggestion", "/api/v1/files/{id}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/tickets/{ticketNo}/actions/{action}", "/api/v1/tickets/{ticketNo}/notes",
                                "/api/v1/tickets/{ticketNo}/dispute/ask-pm", "/api/v1/tickets/{ticketNo}/dispute/pm-opinion",
                                "/api/v1/tickets/{ticketNo}/dispute/recheck", "/api/v1/tickets/{ticketNo}/dispute/proposal",
                                "/api/v1/tickets/{ticketNo}/dispute/proposal/confirm",
                                "/api/v1/files").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/reports/summary", "/api/v1/reports/summary/export").hasAuthority("REPORT_VIEW")
                        // ReportService and SystemHistory check the role too, because they have names of developers.
                        .requestMatchers(HttpMethod.GET, "/api/v1/reports/developers").hasAuthority("REPORT_DEVELOPER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/admin/audit-log").hasAuthority("AUDIT_VIEW")
                        .requestMatchers(HttpMethod.GET, "/api/v1/dashboard", "/api/v1/ticket-filters").authenticated()
                        // Who is in which chat is decided in ChatAccess. OnlyListening guards the live connection.
                        .requestMatchers(HttpMethod.GET, "/api/v1/chats", "/api/v1/tickets/{ticketNo}/chats", "/api/v1/tickets/{ticketNo}/chats/{channel}/messages", "/ws").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/tickets/{ticketNo}/chats/{channel}/messages", "/api/v1/tickets/{ticketNo}/chats/{channel}/read").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/chat-messages/{id}").authenticated()
                        // Everyone has only the own lines and choices.
                        .requestMatchers("/api/v1/notifications", "/api/v1/notifications/unread-count", "/api/v1/notifications/{id}/read",
                                "/api/v1/notifications/read-all", "/api/v1/notification-preferences").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/users/{id}/backup", "/api/v1/users/{id}/leave").authenticated()
                        .requestMatchers("/api/v1/users", "/api/v1/users/{id}", "/api/v1/users/{id}/resend-invite",
                                "/api/v1/users/{id}/deactivation-check", "/api/v1/users/{id}/deactivate", "/api/v1/users/{id}/activate",
                                "/api/v1/users/import", "/api/v1/users/import/template")
                        .hasAnyAuthority("CLIENT_MEMBER_MANAGE", "DATASOFT_MEMBER_MANAGE")
                        // The Datasoft Administrator reads clients and their products to build the teams.
                        .requestMatchers(HttpMethod.GET, "/api/v1/clients", "/api/v1/clients/{id}/readiness", "/api/v1/clients/{id}/products",
                                "/api/v1/clients/{id}/logo").hasAnyAuthority("CLIENT_MANAGE", "DATASOFT_MEMBER_MANAGE")
                        .requestMatchers(HttpMethod.GET, "/api/v1/my-work").hasAuthority("TICKET_DEVELOP")
                        // Only the PM of this team, which Workload checks.
                        .requestMatchers(HttpMethod.GET, "/api/v1/teams/{id}/workload").hasAuthority("TICKET_PLAN")
                        .requestMatchers("/api/v1/teams", "/api/v1/teams/{id}", "/api/v1/clients/{id}/analyzers").hasAuthority("DATASOFT_MEMBER_MANAGE")
                        .requestMatchers("/api/v1/clients", "/api/v1/clients/{id}", "/api/v1/clients/{id}/first-admin", "/api/v1/clients/{id}/logo",
                                "/api/v1/clients/{id}/products", "/api/v1/products").hasAuthority("CLIENT_MANAGE")
                        .requestMatchers("/api/v1/admin/role-permissions", "/api/v1/admin/sla-policies", "/api/v1/admin/working-hours",
                                "/api/v1/admin/holidays", "/api/v1/admin/settings").hasAuthority("SYSTEM_SETTINGS")
                        .anyRequest().denyAll())
                .build();
    }

    /** The page reads this cookie and sends it back in a header. */
    @Bean
    CsrfTokenRepository csrfTokens() {
        return CookieCsrfTokenRepository.withHttpOnlyFalse();
    }

    /** The login cookie: not readable for scripts, only over a safe connection or on localhost, and never sent from another site. */
    @Bean
    CookieSerializer sessionCookie() {
        DefaultCookieSerializer cookie = new DefaultCookieSerializer();
        cookie.setCookieName("UIR_SESSION");
        cookie.setCookiePath("/");
        cookie.setUseHttpOnlyCookie(true);
        cookie.setUseSecureCookie(true);
        cookie.setSameSite("Strict");
        return cookie;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /** The API file, for making the frontend code. It does not exist in real use. */
    @Bean
    @Order(1)
    @Profile({"dev", "test"})
    SecurityFilterChain apiFile(HttpSecurity http) throws Exception {
        return http
                .securityMatcher("/api/openapi", "/api/openapi/**")
                .requestCache(cache -> cache.disable())
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/api/openapi").permitAll()
                        .anyRequest().denyAll())
                .build();
    }

    /** UIR has its own login (LoginService). Without this bean, Spring makes a user and writes its password to the log. */
    @Bean
    UserDetailsService noSpringUsers() {
        return username -> {
            throw new UsernameNotFoundException("not used");
        };
    }
}
