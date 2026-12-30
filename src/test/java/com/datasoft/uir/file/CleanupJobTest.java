package com.datasoft.uir.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.config.UirProperties;
import com.datasoft.uir.ticket.TicketFlow;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CleanupJobTest extends TicketFlow {

    @Autowired
    CleanupJob job;
    @Autowired
    FileService files;
    @Autowired
    UirProperties settings;

    private Path onDisk(long file) {
        return Path.of(settings.storageDir()).resolve(jdbc.sql("SELECT storage_key FROM attachment WHERE id = ?").param(file).query(String.class).single());
    }

    private boolean exists(long file) {
        return jdbc.sql("SELECT COUNT(*) FROM attachment WHERE id = ?").param(file).query(Integer.class).single() == 1;
    }

    @Test
    void onlyFilesThatNobodyNeedsAreDeleted() throws Exception {
        newCompany();
        Browser root = logIn(reporter);
        long unused = upload(root, "unused.txt");
        long inDraft = upload(root, "draft.txt");
        long inTicket = upload(root, "ticket.txt");
        root.post("/ticket-drafts", "{\"title\":\"Later\",\"fileIds\":[" + inDraft + "]}").andExpect(status().is2xxSuccessful());
        root.post("/tickets", newTicketBody("Now", ",\"fileIds\":[" + inTicket + "]")).andExpect(status().is2xxSuccessful());
        Path file = onDisk(unused);

        clock.forward(Duration.ofHours(23));
        job.run();
        assertThat(exists(unused)).isTrue();

        clock.forward(Duration.ofHours(2));
        Browser later = logIn(reporter);
        long fresh = upload(later, "fresh.txt");
        job.run();
        assertThat(exists(unused)).isFalse();
        assertThat(file).doesNotExist();
        for (long kept : new long[] {inDraft, inTicket, fresh}) {
            assertThat(exists(kept)).isTrue();
            assertThat(Files.exists(onDisk(kept))).isTrue();
        }
    }

    /** Someone saves a draft with this file at the same moment. */
    @Test
    void aFileThatGoesIntoADraftNowIsNotDeleted() throws Exception {
        newCompany();
        long file = upload(logIn(reporter), "late.txt");
        clock.forward(Duration.ofHours(25));
        save(data -> {
            files.hold(List.of(file), reporter.getId());
            CompletableFuture.runAsync(job::run).join();
            return null;
        });
        assertThat(exists(file)).isTrue();
    }

    @Test
    void oldCodesAndLinksAreDeleted() throws Exception {
        newCompany();
        logIn(reporter);
        String links = "INSERT INTO user_token (user_id, purpose, token_hash, expires_at) VALUES (?, 'INVITE', ?, ?)";
        jdbc.sql(links).params(reporter.getId(), "a".repeat(56) + System.nanoTime() % 10_000_000 + "x", "2026-11-01 00:00:00").update();
        jdbc.sql(links).params(reporter.getId(), "b".repeat(56) + System.nanoTime() % 10_000_000 + "x", "2026-12-20 00:00:00").update();
        job.run();
        assertThat(count("login_challenge")).isEqualTo(1);
        assertThat(count("user_token")).isEqualTo(1);
        clock.forward(Duration.ofDays(2));
        job.run();
        assertThat(count("login_challenge")).isZero();
    }

    private int count(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table + " WHERE user_id = ?").param(reporter.getId()).query(Integer.class).single();
    }
}
