package com.datasoft.uir;

import static org.assertj.core.api.Assertions.assertThat;

import com.datasoft.uir.deadline.Holiday;
import com.datasoft.uir.deadline.SlaPolicyRepository;
import com.datasoft.uir.deadline.WorkingHoursRepository;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.TicketStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

class EntityMappingTest extends IntegrationTest {

    @Autowired
    EntityManager em;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    WorkingHoursRepository workingHours;

    @Autowired
    SlaPolicyRepository policies;

    /** The start itself is the test: Hibernate stops the start when an entity and its table differ. */
    @Test
    void theStartComparesEntitiesWithTheDatabase(@Value("${spring.jpa.hibernate.ddl-auto}") String mode) {
        assertThat(mode).isEqualTo("validate");
    }

    @Test
    void everyTableHasAnEntity() {
        List<String> tables = jdbc.sql("""
                SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()
                  AND table_name NOT IN ('flyway_schema_history', 'ticket_sequence')
                  AND LOWER(table_name) NOT LIKE 'spring_session%'""").query(String.class).list();

        // ticket_sequence is only used with the two SQL lines of 7.7.
        assertThat(em.getMetamodel().getEntities())
                .extracting(entity -> entity.getJavaType().getAnnotation(Table.class).name())
                .containsExactlyInAnyOrderElementsOf(tables);
    }

    @Test
    void timesAreNotMovedByATimeZone() {
        assertThat(workingHours.findById(7).orElseThrow().getStartTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(workingHours.findById(7).orElseThrow().getEndTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(policies.findById(Priority.HIGH).orElseThrow().getTargetMinutes()).isEqualTo(540);
    }

    @Test
    @Transactional
    void datesAndTimesAreSavedAsTheyAre() {
        Holiday holiday = new Holiday();
        holiday.setHolidayDate(LocalDate.of(2027, 3, 26));
        holiday.setName("Independence Day");
        em.persist(holiday);
        workingHours.findById(1).orElseThrow().setStartTime(LocalTime.of(8, 30));
        em.flush();
        em.clear();

        assertThat(em.find(Holiday.class, LocalDate.of(2027, 3, 26))).isNotNull();
        assertThat(jdbc.sql("SELECT CAST(holiday_date AS CHAR) FROM holiday").query(String.class).list()).contains("2027-03-26");
        assertThat(jdbc.sql("SELECT CAST(start_time AS CHAR) FROM working_hours WHERE day_of_week = 1").query(String.class).single())
                .startsWith("08:30:00");
    }

    @Test
    @Transactional
    void aTicketIsSavedInUtcWithTheDefaultValues() {
        Ticket ticket = new TestData(em).ticket();
        em.clear();

        Ticket saved = em.find(Ticket.class, ticket.getId());
        assertThat(saved.getSubmittedAt()).isEqualTo(Instant.parse("2026-12-30T03:00:00Z"));
        assertThat(saved.getStatus()).isEqualTo(TicketStatus.NEW);
        assertThat(saved.getRoute()).isEqualTo(TicketRoute.INTERNAL);
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(jdbc.sql("SELECT CAST(submitted_at AS CHAR) FROM ticket WHERE id = ?").param(ticket.getId())
                .query(String.class).single()).startsWith("2026-12-30 03:00:00");
    }
}
