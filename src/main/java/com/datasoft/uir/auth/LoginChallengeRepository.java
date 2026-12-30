package com.datasoft.uir.auth;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface LoginChallengeRepository extends JpaRepository<LoginChallenge, String> {

    /** Only the id: a row that is already loaded is not read again by lockById. */
    @Query("SELECT c.user.id FROM LoginChallenge c WHERE c.id = :id")
    Optional<Long> userIdOf(String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM LoginChallenge c WHERE c.id = :id")
    Optional<LoginChallenge> lockById(String id);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE LoginChallenge c SET c.usedAt = :now WHERE c.user.id = :userId AND c.usedAt IS NULL")
    void cancelOpen(long userId, Instant now);
}
