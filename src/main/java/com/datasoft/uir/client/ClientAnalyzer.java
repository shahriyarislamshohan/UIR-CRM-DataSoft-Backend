package com.datasoft.uir.client;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;

@Entity
@Table(name = "client_analyzer")
public class ClientAnalyzer {

    @EmbeddedId
    private Id id;

    @Column(name = "is_primary", nullable = false)
    private boolean isPrimary;

    public Id getId() {
        return id;
    }

    public void setId(Id id) {
        this.id = id;
    }

    public boolean isIsPrimary() {
        return isPrimary;
    }

    public void setIsPrimary(boolean isPrimary) {
        this.isPrimary = isPrimary;
    }

    @Embeddable
    public record Id(
            @Column(name = "client_id", nullable = false) long clientId,
            @Column(name = "analyzer_id", nullable = false) long analyzerId)
            implements Serializable {
    }
}
