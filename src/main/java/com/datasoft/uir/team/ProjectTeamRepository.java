package com.datasoft.uir.team;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ProjectTeamRepository extends JpaRepository<ProjectTeam, Long> {

    @Query(value = "SELECT t FROM ProjectTeam t JOIN FETCH t.client LEFT JOIN FETCH t.pm WHERE :clientId IS NULL OR t.client.id = :clientId",
            countQuery = "SELECT COUNT(t) FROM ProjectTeam t WHERE :clientId IS NULL OR t.client.id = :clientId")
    Page<ProjectTeam> search(Long clientId, Pageable paging);

    @Query("SELECT COUNT(t) > 0 FROM ProjectTeam t WHERE t.client.id = :clientId AND t.name = :name AND t.id <> :notThis")
    boolean nameIsUsed(long clientId, String name, long notThis);
}
