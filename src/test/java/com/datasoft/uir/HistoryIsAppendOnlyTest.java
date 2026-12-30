package com.datasoft.uir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.datasoft.uir.chat.ChatChannel;
import com.datasoft.uir.chat.ChatMessage;
import com.datasoft.uir.chat.ChatMessageRevision;
import com.datasoft.uir.common.audit.AuditLog;
import com.datasoft.uir.ticket.domain.ActorRole;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketEvent;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class HistoryIsAppendOnlyTest extends IntegrationTest {

    @Autowired
    EntityManager em;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void oneRowInEachHistoryTable() {
        Ticket ticket = new TestData(em).ticket();
        Instant now = Instant.parse("2026-12-30T03:00:00Z");
        em.persist(new TicketEvent(ticket, TicketAction.SUBMIT, null, TicketStatus.NEW, ticket.getReporter(), ActorRole.ROOT_USER,
                Visibility.CLIENT, "Reported the problem", Map.of(), false, now));
        em.persist(new AuditLog(null, null, null, "TEST", "TEST", "1", Map.of("old", "a"), null, now));
        ChatMessage message = new ChatMessage();
        message.setTicket(ticket);
        message.setChannel(ChatChannel.REPORTER_SUPERVISOR);
        message.setSender(ticket.getReporter());
        message.setClientMsgId(UUID.randomUUID().toString());
        message.setBody("new text");
        message.setCreatedAt(now);
        em.persist(message);
        em.persist(new ChatMessageRevision(message, "old text", now));
        em.flush();
    }

    @ParameterizedTest
    @CsvSource({
            "ticket_event, UPDATE ticket_event SET public_message = 'x'",
            "ticket_event, DELETE FROM ticket_event",
            "audit_log, UPDATE audit_log SET action = 'x'",
            "audit_log, DELETE FROM audit_log",
            "chat_message_revision, UPDATE chat_message_revision SET old_body = 'x'",
            "chat_message_revision, DELETE FROM chat_message_revision"})
    void historyCannotBeChangedOrDeleted(String table, String sql) {
        assertThat(jdbc.sql("SELECT COUNT(*) FROM " + table).query(Integer.class).single()).isPositive();

        assertThatThrownBy(() -> jdbc.sql(sql).update()).rootCause().hasMessage(table + " is append only");
    }
}
