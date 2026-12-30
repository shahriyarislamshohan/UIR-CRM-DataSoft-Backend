package com.datasoft.uir.notification;

import com.datasoft.uir.common.Secrets;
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

    private final OutboundMessageRepository messages;
    private final Secrets secrets;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public Outbox(OutboundMessageRepository messages, Secrets secrets, Clock clock, ApplicationEventPublisher events) {
        this.messages = messages;
        this.secrets = secrets;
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
        Instant now = clock.instant();
        OutboundMessage message = new OutboundMessage();
        message.setChannel(OutboundChannel.EMAIL);
        message.setRecipient(to);
        message.setTemplate(template.name());
        message.setPayload(payload);
        message.setNextAttemptAt(now);
        message.setCreatedAt(now);
        messages.save(message);
        events.publishEvent(new OutboxWaker.NewMessage());
    }
}
