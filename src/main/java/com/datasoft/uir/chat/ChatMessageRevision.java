package com.datasoft.uir.chat;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.Immutable;

/** Rows are added and never changed. The database refuses updates and deletes too (V2). */
@Immutable
@Entity
@Table(name = "chat_message_revision")
public class ChatMessageRevision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "message_id", nullable = false)
    private ChatMessage message;

    @Column(name = "old_body", nullable = false, columnDefinition = "TEXT")
    private String oldBody;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    protected ChatMessageRevision() {
    }

    public ChatMessageRevision(ChatMessage message, String oldBody, Instant changedAt) {
        this.message = message;
        this.oldBody = oldBody;
        this.changedAt = changedAt;
    }

    public Long getId() {
        return id;
    }

    public ChatMessage getMessage() {
        return message;
    }

    public String getOldBody() {
        return oldBody;
    }

    public Instant getChangedAt() {
        return changedAt;
    }
}
