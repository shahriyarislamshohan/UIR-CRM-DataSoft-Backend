package com.datasoft.uir.config;

import com.datasoft.uir.common.error.ApiError;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.servers.Server;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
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

    /**
     * Numbers, yes or no values and lists of an answer are always there, so the page does not have to check them. Other values
     * that are always there have @NotNull in the record.
     */
    @Bean
    ModelConverter alwaysThere() {
        return new ModelConverter() {
            @Override
            public Schema<?> resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
                Schema<?> answer = chain.hasNext() ? chain.next().resolve(type, context, chain) : null;
                Class<?> raw = Json.mapper().constructType(type.getType()).getRawClass();
                if (raw.isRecord() && !raw.getSimpleName().endsWith("Request")) {
                    String name = answer != null && answer.get$ref() != null ? answer.get$ref().replace("#/components/schemas/", "") : null;
                    Schema<?> model = name == null ? answer : context.getDefinedModels().get(name);
                    if (model != null && model.getProperties() != null) {
                        Arrays.stream(raw.getRecordComponents())
                                .filter(part -> part.getType().isPrimitive() || Collection.class.isAssignableFrom(part.getType()))
                                .map(RecordComponent::getName).filter(model.getProperties()::containsKey).forEach(model::addRequiredItem);
                    }
                }
                return answer;
            }
        };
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
