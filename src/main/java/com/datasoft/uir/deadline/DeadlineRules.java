package com.datasoft.uir.deadline;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.audit.AuditLogService;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.ticket.domain.Priority;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The common rules for deadlines: time for each priority, working hours and holidays (UC6 and 6.1). */
@Service
@Transactional
public class DeadlineRules {

    private static final int MOST_HOURS = 2000;
    private static final int MOST_DAYS = 250;

    /** value and unit are null for LOW. */
    public record Policy(Priority priority, Integer value, DeadlineUnit unit) {
    }

    /** start and end are null on a closed day. */
    public record Day(DayOfWeek day, boolean working, LocalTime start, LocalTime end) {
    }

    private final SlaPolicyRepository policies;
    private final WorkingHoursRepository hours;
    private final HolidayRepository holidays;
    private final AuditLogService audit;

    public DeadlineRules(SlaPolicyRepository policies, WorkingHoursRepository hours, HolidayRepository holidays, AuditLogService audit) {
        this.policies = policies;
        this.hours = hours;
        this.holidays = holidays;
        this.audit = audit;
    }

    // ---- time to solve

    @Transactional(readOnly = true)
    public List<Policy> policies() {
        return policies.findAll().stream().map(row -> new Policy(row.getPriority(), row.getEnteredValue(), row.getEnteredUnit()))
                .sorted(Comparator.comparing(Policy::priority)).toList();
    }

    /** Both or nothing, because the page saves them with one button. week can be null. */
    public List<Policy> changePolicies(CurrentUser me, List<Policy> changes, List<Day> week) {
        if (week != null) {
            changeWeek(me, week);
        }
        hours.lockAll();
        Map<String, Object> before = policyTexts();
        for (Policy change : changes) {
            if (change.priority() == Priority.LOW) {
                if (change.value() != null || change.unit() != null) {
                    throw broken("For Low, the PM chooses the date.");
                }
                continue;
            }
            if (change.value() == null || change.unit() == null) {
                throw broken("Every box needs a number above 0.");
            }
            int most = change.unit() == DeadlineUnit.DAYS_WORKING ? MOST_DAYS : MOST_HOURS;
            if (change.value() < 1 || change.value() > most) {
                throw broken("Please write a number from 1 to " + most + ".");
            }
            SlaPolicy row = policies.findById(change.priority()).orElseThrow();
            row.setEnteredValue(change.value());
            row.setEnteredUnit(change.unit());
            workOutTarget(row);
        }
        policies.flush();
        audit.recordChange(me, null, "DEADLINES_CHANGED", "sla_policy", "all", before, policyTexts());
        return policies();
    }

    private void workOutTarget(SlaPolicy row) {
        int minutes = switch (row.getEnteredUnit()) {
            case HOURS_CALENDAR, HOURS_WORKING -> 60;
            case DAYS_WORKING -> minutesOfOneDay();
        };
        row.setTargetMinutes(Math.multiplyExact(row.getEnteredValue(), minutes));
        row.setClockType(row.getEnteredUnit() == DeadlineUnit.HOURS_CALENDAR ? ClockType.CALENDAR : ClockType.WORKING);
    }

    /** One working day is the shortest open day. */
    private int minutesOfOneDay() {
        return hours.findAll().stream().filter(WorkingHours::isIsWorking)
                .mapToInt(day -> (int) Duration.between(day.getStartTime(), day.getEndTime()).toMinutes()).min().orElseThrow();
    }

    private Map<String, Object> policyTexts() {
        Map<String, Object> texts = new LinkedHashMap<>();
        policies().forEach(policy -> texts.put(policy.priority().name(), policy.value() == null ? null : policy.value() + " " + policy.unit()));
        return texts;
    }

    // ---- working hours

    /** The week starts on Sunday, as in the design. */
    @Transactional(readOnly = true)
    public List<Day> week() {
        return hours.findAll().stream().map(row -> new Day(DayOfWeek.of(row.getDayOfWeek()), row.isIsWorking(), row.getStartTime(), row.getEndTime()))
                .sorted(Comparator.comparing(day -> day.day().getValue() % 7)).toList();
    }

    public List<Day> changeWeek(CurrentUser me, List<Day> week) {
        if (week.stream().map(Day::day).distinct().count() != 7) {
            throw broken("Every day of the week is needed once.");
        }
        if (week.stream().noneMatch(Day::working)) {
            throw broken("At least one day must be open. Otherwise no deadline would ever come.");
        }
        hours.lockAll();
        Map<String, Object> before = dayTexts();
        for (Day day : week) {
            // Shorter than an hour is always a mistake, and it would make every deadline very short.
            if (day.working() && (day.start() == null || day.end() == null || day.end().isBefore(day.start())
                    || Duration.between(day.start(), day.end()).toMinutes() < 60)) {
                throw broken("An open day needs a start and an end, with at least one hour between.");
            }
            WorkingHours row = hours.findById(day.day().getValue()).orElseThrow();
            row.setIsWorking(day.working());
            row.setStartTime(day.working() ? day.start() : null);
            row.setEndTime(day.working() ? day.end() : null);
        }
        hours.flush();
        // The length of a day may be different now.
        policies.findAll().stream().filter(row -> row.getEnteredUnit() == DeadlineUnit.DAYS_WORKING).forEach(this::workOutTarget);
        audit.recordChange(me, null, "WORKING_HOURS_CHANGED", "working_hours", "week", before, dayTexts());
        return week();
    }

    private Map<String, Object> dayTexts() {
        Map<String, Object> texts = new LinkedHashMap<>();
        week().forEach(day -> texts.put(day.day().name(), day.working() ? day.start() + " to " + day.end() : "closed"));
        return texts;
    }

    // ---- holidays

    @Transactional(readOnly = true)
    public Map<LocalDate, String> holidays() {
        Map<LocalDate, String> all = new TreeMap<>();
        holidays.findAll(Sort.by("holidayDate")).forEach(row -> all.put(row.getHolidayDate(), row.getName()));
        return all;
    }

    /** The list takes the place of the old one. */
    public Map<LocalDate, String> changeHolidays(CurrentUser me, Map<LocalDate, String> wanted) {
        Map<LocalDate, String> old = holidays();
        old.keySet().stream().filter(date -> !wanted.containsKey(date)).forEach(holidays::deleteById);
        wanted.forEach((date, name) -> {
            Holiday row = holidays.findById(date).orElseGet(Holiday::new);
            row.setHolidayDate(date);
            row.setName(name.strip());
            holidays.save(row);
        });
        holidays.flush();
        Map<String, Object> before = new TreeMap<>();
        Map<String, Object> after = new TreeMap<>();
        old.forEach((date, name) -> {
            before.put(date.toString(), name);
            after.put(date.toString(), null);
        });
        wanted.forEach((date, name) -> after.put(date.toString(), name.strip()));
        audit.recordChange(me, null, "HOLIDAYS_CHANGED", "holiday", "list", before, after);
        return holidays();
    }

    private static ApiException broken(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }
}
