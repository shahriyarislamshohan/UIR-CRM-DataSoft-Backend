package com.datasoft.uir.auth;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UserTokenRepository extends JpaRepository<UserToken, Long> {

    @Query("SELECT t FROM UserToken t JOIN FETCH t.user WHERE t.tokenHash = :hash")
    Optional<UserToken> findByHash(String hash);

    /** Only the id: a row that is already loaded is not read again by lockByHash. */
    @Query("SELECT t.user.id FROM UserToken t WHERE t.tokenHash = :hash")
    Optional<Long> userIdByHash(String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM UserToken t WHERE t.tokenHash = :hash")
    Optional<UserToken> lockByHash(String hash);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE UserToken t SET t.usedAt = :now WHERE t.user.id = :userId AND t.usedAt IS NULL")
    void cancelOpen(long userId, Instant now);
}
