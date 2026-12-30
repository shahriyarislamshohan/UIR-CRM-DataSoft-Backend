package com.datasoft.uir.notification;

import com.datasoft.uir.common.Secrets;
import com.datasoft.uir.config.UirProperties;
import com.datasoft.uir.user.AppUser;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Saves emails that must go out (10.3). OutboxJob sends them later, so a slow mail server never stops a user. */
@Service
public class Outbox {

    /** The part of the payload that is encrypted, and deleted after sending: a code or a link. */
    static final String SECRET = "secret";
    static final String SUBJECT = "subject";

    private final OutboundMessageRepository messages;
    private final Secrets secrets;
    private final UirProperties properties;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public Outbox(OutboundMessageRepository messages, Secrets secrets, UirProperties properties, Clock clock, ApplicationEventPublisher events) {
        this.messages = messages;
        this.secrets = secrets;
        this.properties = properties;
        this.clock = clock;
        this.events = events;
    }

    /** Must run inside the transaction of the change. Never put a code or a link in values: they are for secret. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void email(String to, EmailTemplate template, Map<String, String> values, String secret) {
        Map<String, Object> payload = new HashMap<>(values);
        if (secret != null) {
            payload.put(SECRET, secrets.encrypt(secret));
        }
        save(OutboundChannel.EMAIL, to, template, payload, null);
    }

    /** Only the number, the title and a link. Never the text of a chat or of a file (10.2, rule 6). */
    @Transactional(propagation = Propagation.MANDATORY)
    void notification(AppUser to, Notification about) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("name", to.getFullName());
        // A line break in a name must not become a new line in the head of the email.
        payload.put(SUBJECT, about.getTitle().replaceAll("\\p{Cntrl}+", " "));
        payload.put("text", about.getBody());
        payload.put("link", about.getTicket() == null ? properties.baseUrl() : properties.baseUrl() + "/tickets/" + about.getTicket().getTicketNo());
        save(OutboundChannel.EMAIL, to.getEmail(), EmailTemplate.NOTIFICATION, payload, about);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void sms(String phone, Notification about) {
        save(OutboundChannel.SMS, phone, EmailTemplate.NOTIFICATION, new HashMap<>(Map.of("text", "UIR: " + about.getTitle())), about);
    }

    private void save(OutboundChannel channel, String to, EmailTemplate template, Map<String, Object> payload, Notification about) {
        Instant now = clock.instant();
        OutboundMessage message = new OutboundMessage();
        message.setChannel(channel);
        message.setRecipient(to);
        message.setTemplate(template.name());
        message.setPayload(payload);
        message.setNotification(about);
        message.setNextAttemptAt(now);
        message.setCreatedAt(now);
        messages.save(message);
        events.publishEvent(new OutboxWaker.NewMessage());
    }
}
