package com.datasoft.uir.team;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;

@Entity
@Table(name = "team_member")
public class TeamMember {

    @EmbeddedId
    private Id id;



    public Id getId() {
        return id;
    }

    public void setId(Id id) {
        this.id = id;
    }

    @Embeddable
    public record Id(
            @Column(name = "team_id", nullable = false) long teamId,
            @Column(name = "developer_id", nullable = false) long developerId)
            implements Serializable {
    }
}
