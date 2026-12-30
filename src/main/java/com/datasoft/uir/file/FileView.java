package com.datasoft.uir.file;

import java.time.Instant;

/** A file as a link. Open it with GET /files/{id}. */
public record FileView(long id, String name, String contentType, long sizeBytes, Instant uploadedAt) {
}
