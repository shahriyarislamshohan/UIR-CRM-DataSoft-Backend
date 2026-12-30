package com.datasoft.uir.config;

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
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) throws Exception {
        return http
                .csrf(csrf -> csrf.spa())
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
                        .anyRequest().denyAll())
                .build();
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

    /** UIR has its own login (phase 2). Without this bean, Spring makes a user and writes its password to the log. */
    @Bean
    UserDetailsService noSpringUsers() {
        return username -> {
            throw new UsernameNotFoundException("not used");
        };
    }
}
