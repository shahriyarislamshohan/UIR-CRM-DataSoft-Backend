package com.datasoft.uir.file;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/** A file as a link. Open it with GET /files/{id}. */
public record FileView(long id, @NotNull String name, @NotNull String contentType, long sizeBytes, Instant uploadedAt) {
}
