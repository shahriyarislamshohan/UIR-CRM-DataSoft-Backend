package com.datasoft.uir.config;

import com.datasoft.uir.common.error.ApiError;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile({"dev", "test"})
public class OpenApiConfig {

    static {
        // One shared type for each enum, not a copy in every record.
        ModelResolver.enumsAsRef = true;
    }

    @Bean
    OpenAPI uirApi() {
        // "/" and not a full address, so the page always calls its own server.
        return new OpenAPI().info(new Info().title("UIR").version("v1")).servers(List.of(new Server().url("/")));
    }

    /** Every path can answer with the error format of 8.1. */
    @Bean
    OpenApiCustomizer errorFormat() {
        return api -> {
            ModelConverters.getInstance(true).readAll(ApiError.class).forEach(api.getComponents()::addSchemas);
            ApiResponse error = new ApiResponse().description("Error").content(new Content().addMediaType(
                    "application/problem+json", new MediaType().schema(new Schema<>().$ref("#/components/schemas/ApiError"))));
            api.getPaths().values().forEach(path -> path.readOperations()
                    .forEach(operation -> operation.getResponses().addApiResponse("default", error)));
        };
    }
}
