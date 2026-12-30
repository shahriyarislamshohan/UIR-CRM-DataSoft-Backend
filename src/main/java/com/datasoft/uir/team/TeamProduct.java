package com.datasoft.uir.team;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "team_product")
public class TeamProduct {

    @Id
    @Column(name = "client_product_id")
    private long clientProductId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "team_id", nullable = false)
    private ProjectTeam team;

    @Column(name = "client_id", nullable = false)
    private long clientId;

    public long getClientProductId() {
        return clientProductId;
    }

    public void setClientProductId(long clientProductId) {
        this.clientProductId = clientProductId;
    }

    public ProjectTeam getTeam() {
        return team;
    }

    public void setTeam(ProjectTeam team) {
        this.team = team;
    }

    public long getClientId() {
        return clientId;
    }

    public void setClientId(long clientId) {
        this.clientId = clientId;
    }
}
