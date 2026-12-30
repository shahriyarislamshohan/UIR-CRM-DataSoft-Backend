package com.datasoft.uir.deadline;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The ten examples of 6.2. */
class WorkCalendarTest {

    private static final ZoneId DHAKA = ZoneId.of("Asia/Dhaka");

    private static WorkCalendar calendar(LocalDate... holidays) {
        Map<DayOfWeek, WorkCalendar.Hours> week = new EnumMap<>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            if (day != DayOfWeek.FRIDAY && day != DayOfWeek.SATURDAY) {
                week.put(day, new WorkCalendar.Hours(LocalTime.of(9, 0), LocalTime.of(18, 0)));
            }
        }
        return new WorkCalendar(DHAKA, week, Set.of(holidays));
    }

    private static Instant at(String time) {
        return LocalDateTime.parse(time).atZone(DHAKA).toInstant();
    }

    @ParameterizedTest(name = "example {0}")
    @CsvSource({"1, 2026-12-30T15:00, 540, 2026-12-31T15:00", "2, 2026-12-31T15:00, 540, 2027-01-03T15:00", "3, 2027-01-01T11:00, 540, 2027-01-03T18:00",
            "5, 2026-12-30T20:00, 60, 2026-12-31T10:00", "6, 2026-12-30T15:00, 1620, 2027-01-04T15:00", "7a, 2026-12-30T15:00, 270, 2026-12-31T10:30",
            "7b, 2026-12-30T15:00, 405, 2026-12-31T12:45", "10b, 2027-01-03T10:00, 420, 2027-01-03T17:00"})
    void addsWorkingTime(String example, String start, int minutes, String expected) {
        assertThat(calendar().addWorking(at(start), Duration.ofMinutes(minutes))).isEqualTo(at(expected));
    }

    @Test
    void example4AHolidayDoesNotCount() {
        assertThat(calendar(LocalDate.of(2027, 1, 3)).addWorking(at("2026-12-31T15:00"), Duration.ofMinutes(540))).isEqualTo(at("2027-01-04T15:00"));
    }

    @ParameterizedTest(name = "example {0}")
    @CsvSource({"8, 2026-12-31T17:00, 2027-01-03T10:00, 120", "10a, 2026-12-30T17:00, 2026-12-31T15:00, 420"})
    void countsWorkingTimeBetween(String example, String from, String to, int minutes) {
        assertThat(calendar().workingBetween(at(from), at(to))).isEqualTo(Duration.ofMinutes(minutes));
    }

    @Test
    void example9AddsWorkingDays() {
        assertThat(calendar().addWorkingDays(at("2026-12-30T15:00"), 3)).isEqualTo(at("2027-01-04T15:00"));
    }
}
