package com.datasoft.uir.notification;

import com.datasoft.uir.common.Secrets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;

/** Sends waiting emails and SMS (10.3). In rare cases a message arrives twice. That is better than being lost. */
@Component
public class OutboxJob {

    private static final Logger log = LoggerFactory.getLogger(OutboxJob.class);
    private static final Duration STUCK_AFTER = Duration.ofMinutes(10);
    private static final List<Duration> TRY_AGAIN_AFTER =
            List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15), Duration.ofMinutes(60));

    private final OutboundMessageRepository messages;
    private final EmailSender emails;
    private final SmsSender sms;
    private final ITemplateEngine templates;
    private final Secrets secrets;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public OutboxJob(OutboundMessageRepository messages, EmailSender emails, SmsSender sms, ITemplateEngine templates, Secrets secrets,
            Clock clock, PlatformTransactionManager transactions) {
        this.messages = messages;
        this.emails = emails;
        this.sms = sms;
        this.templates = templates;
        this.secrets = secrets;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactions);
    }

    @Scheduled(fixedDelayString = "PT10S")
    public void run() {
        // The rows are saved as SENDING before anything goes out, so two servers never take the same one.
        List<OutboundMessage> due = transaction.execute(status -> {
            // As exact as the database, so the saved time can be compared later.
            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            List<OutboundMessage> rows = messages.findAllById(messages.lockDue(now));
            rows.forEach(row -> {
                row.setState(OutboundState.SENDING);
                row.setNextAttemptAt(now.plus(STUCK_AFTER));
            });
            return rows;
        });
        due.forEach(this::send);
    }

    private void send(OutboundMessage message) {
        if (!clock.instant().isBefore(message.getNextAttemptAt())) {
            return; // The rows before this one took too long. Another run may have it already.
        }
        try {
            deliver(message);
        } catch (RuntimeException e) {
            transaction.executeWithoutResult(status -> messages.lockById(message.getId())
                    // When another run took it over in the meantime, that run decides. It may be sent already, without its secret.
                    .filter(row -> row.getState() == OutboundState.SENDING && row.getNextAttemptAt().equals(message.getNextAttemptAt()))
                    .ifPresent(row -> failed(row, e)));
            return;
        }
        transaction.executeWithoutResult(status -> {
            OutboundMessage row = messages.lockById(message.getId()).orElseThrow();
            row.setState(OutboundState.SENT);
            row.setSentAt(clock.instant());
            row.setLastError(null);
            forgetSecret(row);
        });
    }

    private void deliver(OutboundMessage message) {
        Map<String, Object> values = new HashMap<>(message.getPayload());
        values.computeIfPresent(Outbox.SECRET, (key, encrypted) -> secrets.decrypt((String) encrypted));
        if (message.getChannel() == OutboundChannel.SMS) {
            sms.send(message.getRecipient(), String.valueOf(values.get("text")));
            return;
        }
        EmailTemplate template = EmailTemplate.valueOf(message.getTemplate());
        String subject = template.subject() == null ? (String) values.get(Outbox.SUBJECT) : template.subject();
        emails.send(message.getRecipient(), subject, templates.process(template.file(), new Context(null, values)));
    }

    private void failed(OutboundMessage row, RuntimeException error) {
        row.setAttempts(row.getAttempts() + 1);
        // Only the kind of error. Its text could have parts of the email.
        row.setLastError(error.getClass().getSimpleName());
        if (row.getAttempts() > TRY_AGAIN_AFTER.size()) {
            row.setState(OutboundState.FAILED);
            forgetSecret(row);
            log.error("Message {} could not be sent and is given up: {}", row.getId(), row.getLastError());
            return;
        }
        row.setState(OutboundState.PENDING);
        row.setNextAttemptAt(clock.instant().plus(TRY_AGAIN_AFTER.get(row.getAttempts() - 1)));
        log.warn("Message {} could not be sent, try {}: {}", row.getId(), row.getAttempts(), row.getLastError());
    }

    private static void forgetSecret(OutboundMessage row) {
        Map<String, Object> payload = new HashMap<>(row.getPayload());
        payload.remove(Outbox.SECRET);
        row.setPayload(payload);
    }
}
