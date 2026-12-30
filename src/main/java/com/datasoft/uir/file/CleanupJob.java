package com.datasoft.uir.file;

import com.datasoft.uir.common.job.RowByRow;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Removes uploads that nobody used, and old codes and links (6.4). Never a file of a ticket, a chat or a draft. */
@Component
public class CleanupJob {

    private static final Duration UNUSED_FILES = Duration.ofHours(24);
    private static final Duration OLD_CODES = Duration.ofDays(1);
    /** An old link still shows "this link is too old" and can ask for a new one. */
    private static final Duration OLD_LINKS = Duration.ofDays(30);

    private final RowByRow rows;
    private final AttachmentRepository files;
    private final FileStore store;
    private final JdbcClient jdbc;
    private final Clock clock;

    public CleanupJob(RowByRow rows, AttachmentRepository files, FileStore store, JdbcClient jdbc, Clock clock) {
        this.rows = rows;
        this.files = files;
        this.store = store;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Also soon after a start, because the server may be off at night. */
    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT24H")
    public void run() {
        Instant now = clock.instant();
        Instant before = now.minus(UNUSED_FILES);
        rows.run("CleanupJob", after -> files.unused(before, after, RowByRow.MOST), id -> files.lockUnused(id, before).ifPresent(file -> {
            files.delete(file);
            store.deleteAfterCommit(file.getStorageKey());
        }));
        jdbc.sql("DELETE FROM login_challenge WHERE expires_at < ?").param(LocalDateTime.ofInstant(now.minus(OLD_CODES), ZoneOffset.UTC)).update();
        jdbc.sql("DELETE FROM user_token WHERE expires_at < ?").param(LocalDateTime.ofInstant(now.minus(OLD_LINKS), ZoneOffset.UTC)).update();
    }
}
