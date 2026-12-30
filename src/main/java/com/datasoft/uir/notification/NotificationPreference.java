package com.datasoft.uir.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;

@Entity
@Table(name = "notification_preference")
public class NotificationPreference {

    @EmbeddedId
    private Id id;

    @Column(name = "in_app", nullable = false)
    private boolean inApp = true;

    @Column(name = "email", nullable = false)
    private boolean email = true;

    public Id getId() {
        return id;
    }

    public void setId(Id id) {
        this.id = id;
    }

    public boolean isInApp() {
        return inApp;
    }

    public void setInApp(boolean inApp) {
        this.inApp = inApp;
    }

    public boolean isEmail() {
        return email;
    }

    public void setEmail(boolean email) {
        this.email = email;
    }

    @Embeddable
    public record Id(
            @Column(name = "user_id", nullable = false) long userId,
            @Column(name = "type", nullable = false, length = 40) String type)
            implements Serializable {
    }
}
