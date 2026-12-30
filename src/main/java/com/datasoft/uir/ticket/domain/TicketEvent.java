package com.datasoft.uir.ticket.domain;

import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Rows are added and never changed. The database refuses updates and deletes too (V2). */
@Immutable
@Entity
@Table(name = "ticket_event")
public class TicketEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ticket_id", nullable = false)
    private Ticket ticket;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "action", nullable = false)
    private TicketAction action;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "from_status")
    private TicketStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "to_status", nullable = false)
    private TicketStatus toStatus;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id")
    private AppUser actor;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "actor_role", nullable = false)
    private Role actorRole;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "visibility", nullable = false)
    private Visibility visibility;

    @Column(name = "public_message", length = 1000)
    private String publicMessage;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "private_detail")
    private Map<String, Object> privateDetail;

    @Column(name = "admin_override", nullable = false)
    private boolean adminOverride;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected TicketEvent() {
    }

    public TicketEvent(Ticket ticket, TicketAction action, TicketStatus fromStatus, TicketStatus toStatus,
            AppUser actor, Role actorRole, Visibility visibility, String publicMessage,
            Map<String, Object> privateDetail, boolean adminOverride, Instant createdAt) {
        this.ticket = ticket;
        this.action = action;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.actor = actor;
        this.actorRole = actorRole;
        this.visibility = visibility;
        this.publicMessage = publicMessage;
        this.privateDetail = privateDetail;
        this.adminOverride = adminOverride;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public Ticket getTicket() {
        return ticket;
    }

    public TicketAction getAction() {
        return action;
    }

    public TicketStatus getFromStatus() {
        return fromStatus;
    }

    public TicketStatus getToStatus() {
        return toStatus;
    }

    public AppUser getActor() {
        return actor;
    }

    public Role getActorRole() {
        return actorRole;
    }

    public Visibility getVisibility() {
        return visibility;
    }

    public String getPublicMessage() {
        return publicMessage;
    }

    public Map<String, Object> getPrivateDetail() {
        return privateDetail;
    }

    public boolean isAdminOverride() {
        return adminOverride;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
