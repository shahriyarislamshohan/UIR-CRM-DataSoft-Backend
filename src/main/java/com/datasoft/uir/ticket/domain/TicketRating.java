package com.datasoft.uir.ticket.domain;

import com.datasoft.uir.user.AppUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "ticket_rating")
public class TicketRating {

    @Id
    @Column(name = "ticket_id")
    private long ticketId;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "stars", nullable = false)
    private int stars;

    @Column(name = "comment", length = 1000)
    private String comment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "rated_by", nullable = false)
    private AppUser ratedBy;

    @Column(name = "rated_at", nullable = false)
    private Instant ratedAt;

    public long getTicketId() {
        return ticketId;
    }

    public void setTicketId(long ticketId) {
        this.ticketId = ticketId;
    }

    public int getStars() {
        return stars;
    }

    public void setStars(int stars) {
        this.stars = stars;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public AppUser getRatedBy() {
        return ratedBy;
    }

    public void setRatedBy(AppUser ratedBy) {
        this.ratedBy = ratedBy;
    }

    public Instant getRatedAt() {
        return ratedAt;
    }

    public void setRatedAt(Instant ratedAt) {
        this.ratedAt = ratedAt;
    }
}
