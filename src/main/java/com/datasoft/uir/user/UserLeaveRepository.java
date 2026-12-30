package com.datasoft.uir.user;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UserLeaveRepository extends JpaRepository<UserLeave, Long> {

    @Query("SELECT l FROM UserLeave l WHERE l.user.id IN :userIds ORDER BY l.startDate")
    List<UserLeave> ofUsers(Collection<Long> userIds);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM UserLeave l WHERE l.user.id = :userId")
    void deleteOf(long userId);
}
