package com.datasoft.uir.client;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ClientProductRepository extends JpaRepository<ClientProduct, Long> {

    @Query("SELECT p FROM ClientProduct p WHERE p.client.id = :clientId ORDER BY p.name")
    List<ClientProduct> ofClient(long clientId);
}
