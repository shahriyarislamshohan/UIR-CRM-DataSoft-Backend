package com.datasoft.uir.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings from .env.
 *
 * @param secretKey       protects one-time codes and the secrets of waiting emails
 * @param firstAdminEmail empty when no first Overall Administrator must be made
 */
@Validated
@ConfigurationProperties("uir")
public record UirProperties(@NotBlank String baseUrl, @NotBlank @Size(min = 32) String secretKey, String firstAdminEmail,
        @NotBlank String mailFrom) {

    /** Never show the key in a log. */
    @Override
    public String toString() {
        return "UirProperties[baseUrl=" + baseUrl + "]";
    }
}
