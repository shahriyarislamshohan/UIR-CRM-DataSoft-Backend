package com.datasoft.uir.file;

import com.datasoft.uir.config.UirProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Files on the disk, outside the web folders (11.2). The name on the disk is always new and random, never the name of the user. */
@Component
public class FileStore {

    private static final Logger log = LoggerFactory.getLogger(FileStore.class);

    private final Path folder;

    public FileStore(UirProperties settings) {
        this.folder = Path.of(settings.storageDir()).toAbsolutePath().normalize();
    }

    /** Must run in a transaction. When it is undone, the file goes too. */
    public String save(byte[] bytes) {
        String key = UUID.randomUUID().toString();
        after(TransactionSynchronization.STATUS_ROLLED_BACK, key);
        try {
            Files.createDirectories(folder);
            Files.write(path(key), bytes, StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return key;
    }

    public byte[] read(String key) {
        try {
            return Files.readAllBytes(path(key));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** key can be null. */
    public void deleteAfterCommit(String key) {
        if (key != null) {
            after(TransactionSynchronization.STATUS_COMMITTED, key);
        }
    }

    private void after(int wanted, String key) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == wanted) {
                    try {
                        Files.deleteIfExists(path(key));
                    } catch (IOException e) {
                        log.warn("An unused file stays in the storage folder: {}", key);
                    }
                }
            }
        });
    }

    private Path path(String key) {
        // Only names that UIR made itself.
        return folder.resolve(UUID.fromString(key).toString());
    }
}
