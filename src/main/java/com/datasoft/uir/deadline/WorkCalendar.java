package com.datasoft.uir.deadline;

import java.time.*;
import java.util.Map;
import java.util.Set;

/** Pure date maths. No Spring and no database, so it is easy to test. */
public final class WorkCalendar {
    public record Hours(LocalTime start, LocalTime end) {}

    private final ZoneId zone;
    private final Map<DayOfWeek, Hours> week;   // working days only
    private final Set<LocalDate> holidays;

    public WorkCalendar(ZoneId zone, Map<DayOfWeek, Hours> week, Set<LocalDate> holidays) {
        if (week.isEmpty()) throw new IllegalArgumentException("At least one working day is needed");
        this.zone = zone;
        this.week = Map.copyOf(week);
        this.holidays = Set.copyOf(holidays);
    }

    private Hours hoursOn(LocalDate d) {
        return holidays.contains(d) ? null : week.get(d.getDayOfWeek());
    }

    /** The moment when this much working time has passed after start. */
    public Instant addWorking(Instant start, Duration amount) {
        if (amount.isNegative()) throw new IllegalArgumentException("amount must not be negative");
        if (amount.isZero()) return start;
        ZonedDateTime cursor = start.atZone(zone);
        Duration left = amount;
        for (int i = 0; i < 3660; i++) {
            LocalDate day = cursor.toLocalDate();
            Hours h = hoursOn(day);
            if (h != null) {
                ZonedDateTime open = day.atTime(h.start()).atZone(zone);
                ZonedDateTime close = day.atTime(h.end()).atZone(zone);
                ZonedDateTime from = cursor.isAfter(open) ? cursor : open;
                if (from.isBefore(close)) {
                    Duration today = Duration.between(from, close);
                    if (left.compareTo(today) <= 0) return from.plus(left).toInstant();
                    left = left.minus(today);
                }
            }
            cursor = day.plusDays(1).atStartOfDay(zone);
        }
        throw new IllegalStateException("No working time found in ten years");
    }

    /** Working time between two moments. Zero when to is not after from. */
    public Duration workingBetween(Instant from, Instant to) {
        if (!to.isAfter(from)) return Duration.ZERO;
        ZonedDateTime a = from.atZone(zone), b = to.atZone(zone);
        Duration sum = Duration.ZERO;
        for (LocalDate d = a.toLocalDate(); !d.isAfter(b.toLocalDate()); d = d.plusDays(1)) {
            Hours h = hoursOn(d);
            if (h == null) continue;
            ZonedDateTime s = d.atTime(h.start()).atZone(zone), e = d.atTime(h.end()).atZone(zone);
            if (a.isAfter(s)) s = a;
            if (b.isBefore(e)) e = b;
            if (e.isAfter(s)) sum = sum.plus(Duration.between(s, e));
        }
        return sum;
    }

    /** Same clock time, n working days later. Used for automatic closing. */
    public Instant addWorkingDays(Instant start, int n) {
        ZonedDateTime z = start.atZone(zone);
        LocalDate d = z.toLocalDate();
        for (int found = 0, guard = 0; found < n; guard++) {
            if (guard > 3660) throw new IllegalStateException("No working day found in ten years");
            d = d.plusDays(1);
            if (hoursOn(d) != null) found++;
        }
        return d.atTime(z.toLocalTime()).atZone(zone).toInstant();
    }
}
