package com.datasoft.uir.client;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ClientRepository extends JpaRepository<Client, Long> {

    /** Changes of the products, teams and Analyzers of one client wait for each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Client c WHERE c.id = :id")
    Optional<Client> lockById(long id);

    boolean existsByCode(String code);

    boolean existsByName(String name);

    @Query("SELECT c FROM Client c WHERE c.name LIKE :text ESCAPE '!' OR c.code LIKE :text ESCAPE '!'")
    Page<Client> search(String text, Pageable paging);
}
