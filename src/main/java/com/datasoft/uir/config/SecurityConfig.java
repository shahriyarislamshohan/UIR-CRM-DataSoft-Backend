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
