package com.datasoft.uir.chat;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;

@Entity
@Table(name = "chat_mention")
public class ChatMention {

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
            @Column(name = "message_id", nullable = false) long messageId,
            @Column(name = "user_id", nullable = false) long userId)
            implements Serializable {
    }
}
