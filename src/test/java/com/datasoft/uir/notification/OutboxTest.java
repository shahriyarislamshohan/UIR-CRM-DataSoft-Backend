package com.datasoft.uir.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.datasoft.uir.FlowTest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class OutboxTest extends FlowTest {

    @Autowired
    Outbox emails;

    private String waiting() {
        String address = "outbox-" + System.nanoTime() + "@example.com";
        save(data -> {
            emails.email(address, EmailTemplate.LOGIN_CODE, Map.of("name", "<b>Rumana</b>", "minutes", "5"), "482913");
            return null;
        });
        return address;
    }

    private String state(String address) {
        return column(address, "CONCAT(state, ' ', attempts)");
    }

    private String column(String address, String column) {
        return jdbc.sql("SELECT " + column + " FROM outbound_message WHERE recipient = ?").param(address).query(String.class).single();
    }

    @Test
    void aMessageIsSentOnceAndNamesAreNeverHtml() {
        String address = waiting();
        outbox.run();
        outbox.run();

        assertThat(state(address)).isEqualTo("SENT 0");
        assertThat(mail.to(address)).singleElement().satisfies(sent -> assertThat(sent.html()).contains("482913", "&lt;b&gt;Rumana"));
    }

    @Test
    void oneBadAddressDoesNotStopTheOthers() {
        String bad = waiting();
        String good = waiting();
        mail.setBroken(bad);
        outbox.run();
        assertThat(state(bad)).isEqualTo("PENDING 1");
        assertThat(state(good)).isEqualTo("SENT 0");
        assertThat(mail.to(good)).hasSize(1);
    }

    @Test
    void aFailedMessageIsTriedAgainAfter1And5And15And60Minutes() {
        String address = waiting();
        mail.setBroken(true);
        outbox.run();
        int tries = 1;
        for (int minutes : new int[] {1, 5, 15, 60}) {
            assertThat(state(address)).isEqualTo("PENDING " + tries);
            clock.forward(Duration.ofMinutes(minutes).minusSeconds(1));
            outbox.run();
            assertThat(state(address)).isEqualTo("PENDING " + tries);
            clock.forward(Duration.ofSeconds(1));
            outbox.run();
            tries++;
        }
        assertThat(state(address)).isEqualTo("FAILED 5");
        assertThat(column(address, "last_error")).isEqualTo("IllegalStateException");
        assertThat(column(address, "payload")).doesNotContain("secret");

        mail.setBroken(false);
        clock.forward(Duration.ofDays(1));
        outbox.run();
        assertThat(mail.to(address)).isEmpty();
    }

    @Test
    void aLateFailureDoesNotSendAMessageAgainWithoutItsCode() {
        String address = waiting();
        // While the first run hangs, a second run takes the message over and sends it. Then the first run fails.
        mail.beforeNext(() -> {
            clock.forward(Duration.ofMinutes(10));
            outbox.run();
            mail.setBroken(true);
        });
        outbox.run();
        assertThat(state(address)).isEqualTo("SENT 0");

        mail.setBroken(false);
        clock.forward(Duration.ofDays(1));
        outbox.run();
        assertThat(mail.to(address)).singleElement().satisfies(sent -> assertThat(sent.html()).contains("482913"));
    }

    @Test
    void aMessageThatHangsIsSentAgainAfter10Minutes() {
        String address = waiting();
        Instant until = clock.instant().plus(Duration.ofMinutes(10));
        jdbc.sql("UPDATE outbound_message SET state = 'SENDING', next_attempt_at = ? WHERE recipient = ?")
                .params(LocalDateTime.ofInstant(until, ZoneOffset.UTC), address).update();
        outbox.run();
        assertThat(mail.to(address)).isEmpty();
        clock.forward(Duration.ofMinutes(10));
        outbox.run();
        assertThat(mail.to(address)).hasSize(1);
    }
}
