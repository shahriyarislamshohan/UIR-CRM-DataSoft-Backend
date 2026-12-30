package com.datasoft.uir.client;

import com.datasoft.uir.user.AppUser;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ClientAnalyzerRepository extends JpaRepository<ClientAnalyzer, ClientAnalyzer.Id> {

    /** The main Analyzer first. People who are turned off do not count. */
    @Query("""
            SELECT u FROM ClientAnalyzer a JOIN AppUser u ON u.id = a.id.analyzerId
            WHERE a.id.clientId = :clientId AND a.isPrimary = :main AND u.status <> 'DEACTIVATED' ORDER BY u.fullName""")
    List<AppUser> ofClient(long clientId, boolean main);

    @Query("""
            SELECT u FROM ClientAnalyzer a JOIN AppUser u ON u.id = a.id.analyzerId
            WHERE a.id.clientId = :clientId AND u.status = 'ACTIVE' ORDER BY a.isPrimary DESC, u.fullName""")
    List<AppUser> active(long clientId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM ClientAnalyzer a WHERE a.id.clientId = :clientId")
    void deleteOf(long clientId);
}
