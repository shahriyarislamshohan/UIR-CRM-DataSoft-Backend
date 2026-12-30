package com.datasoft.uir.user;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    /** The lock makes tries at the same moment wait for each other, so every wrong password is counted. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM AppUser u WHERE u.email = :email")
    Optional<AppUser> lockByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM AppUser u WHERE u.id = :id")
    Optional<AppUser> lockById(long id);

    /** Others can still read and hold this person, but nobody can change them until the end of this transaction. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT u FROM AppUser u WHERE u.id = :id AND u.status <> 'DEACTIVATED'")
    Optional<AppUser> hold(long id);

    Optional<AppUser> findByEmail(String email);

    boolean existsByEmail(String email);

    @Query("SELECT u FROM AppUser u LEFT JOIN FETCH u.client WHERE u.id = :id")
    Optional<AppUser> findWithClient(long id);

    boolean existsByRoleAndStatusNot(Role role, UserStatus status);

    boolean existsByClientIdAndRoleAndStatusNot(long clientId, Role role, UserStatus status);

    long countByRoleAndStatus(Role role, UserStatus status);

    /** roles is what the asking person may see. clientId is null for no filter. text has its own % signs and "!" as escape. */
    @Query(value = """
            SELECT u FROM AppUser u LEFT JOIN FETCH u.client LEFT JOIN FETCH u.supervisor LEFT JOIN FETCH u.backupUser
            WHERE u.role IN :roles AND (:clientId IS NULL OR u.client.id = :clientId) AND (:status IS NULL OR u.status = :status)
              AND (u.fullName LIKE :text ESCAPE '!' OR u.email LIKE :text ESCAPE '!')""",
            countQuery = """
            SELECT COUNT(u) FROM AppUser u
            WHERE u.role IN :roles AND (:clientId IS NULL OR u.client.id = :clientId) AND (:status IS NULL OR u.status = :status)
              AND (u.fullName LIKE :text ESCAPE '!' OR u.email LIKE :text ESCAPE '!')""")
    Page<AppUser> search(List<Role> roles, Long clientId, UserStatus status, String text, Pageable paging);

    /** People who could take over the work of someone. clientId is null for Datasoft people. */
    @Query("""
            SELECT u FROM AppUser u WHERE u.role = :role AND u.status = :status AND u.id <> :notThis
              AND (u.client.id = :clientId OR (:clientId IS NULL AND u.client IS NULL)) ORDER BY u.fullName, u.id""")
    List<AppUser> others(long notThis, Role role, Long clientId, UserStatus status);

    @Query("SELECT COUNT(u) FROM AppUser u WHERE u.supervisor.id = :supervisorId AND u.status <> 'DEACTIVATED'")
    int countRootUsersOf(long supervisorId);

    @Query("SELECT u FROM AppUser u WHERE u.supervisor.id = :supervisorId")
    List<AppUser> rootUsersOf(long supervisorId);

    @Query("SELECT u FROM AppUser u WHERE u.backupUser.id = :backupId")
    List<AppUser> withBackup(long backupId);

    /** The person who stands in today, when this one is on leave. */
    @Query("""
            SELECT b FROM AppUser u JOIN u.backupUser b WHERE u.id = :userId AND b.role = u.role AND b.status = 'ACTIVE'
              AND EXISTS (SELECT 1 FROM UserLeave l WHERE l.user.id = u.id AND l.startDate <= :today AND l.endDate >= :today)""")
    Optional<AppUser> backupOnLeave(long userId, LocalDate today);

    @Query("SELECT COUNT(l) > 0 FROM UserLeave l WHERE l.user.id = :userId AND l.startDate <= :today AND l.endDate >= :today")
    boolean isOnLeave(long userId, LocalDate today);

    /** Both days count. The same role is needed, because the backup gets the rights of that person. */
    @Query("""
            SELECT u.id FROM AppUser u JOIN AppUser b ON b.id = :backupId
            WHERE u.backupUser.id = b.id AND u.role = b.role
              AND EXISTS (SELECT 1 FROM UserLeave l WHERE l.user.id = u.id AND l.startDate <= :today AND l.endDate >= :today)""")
    List<Long> idsOnLeaveWithBackup(long backupId, LocalDate today);
}
