package com.datasoft.uir.deadline;

import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.user.AppUser;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The life of a deadline (6.3). The caller has locked the ticket already: always the ticket first, then its deadline. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class DeadlineService {

    private static final Duration FARTHEST = Duration.ofDays(366);

    private final TicketDeadlineRepository deadlines;
    private final SlaPolicyRepository policies;
    private final WorkingHoursRepository hours;
    private final HolidayRepository holidays;
    private final SettingsService settings;

    public DeadlineService(TicketDeadlineRepository deadlines, SlaPolicyRepository policies, WorkingHoursRepository hours,
            HolidayRepository holidays, SettingsService settings) {
        this.deadlines = deadlines;
        this.policies = policies;
        this.hours = hours;
        this.holidays = holidays;
        this.settings = settings;
    }

    /** With the working hours and holidays of now. */
    public WorkCalendar calendar() {
        Map<DayOfWeek, WorkCalendar.Hours> week = new EnumMap<>(DayOfWeek.class);
        hours.findAll().stream().filter(WorkingHours::isIsWorking)
                .forEach(day -> week.put(DayOfWeek.of(day.getDayOfWeek()), new WorkCalendar.Hours(day.getStartTime(), day.getEndTime())));
        Set<LocalDate> closed = holidays.findAll().stream().map(Holiday::getHolidayDate).collect(Collectors.toSet());
        return new WorkCalendar(settings.zone(), week, closed);
    }

    /** The date that UIR fills in. Empty for LOW: a person chooses the date. */
    public Optional<Instant> suggest(Priority priority, Instant now) {
        SlaPolicy policy = policies.findById(priority).orElseThrow();
        return Optional.ofNullable(policy.getTargetMinutes())
                .map(minutes -> after(policy.getClockType(), calendar(), now, Duration.ofMinutes(minutes)));
    }

    /** For the buttons, for example "Within 2 hours". Empty for LOW. */
    public String within(Priority priority) {
        SlaPolicy policy = policies.findById(priority).orElseThrow();
        if (policy.getEnteredValue() == null) {
            return null;
        }
        String unit = policy.getEnteredUnit() == DeadlineUnit.DAYS_WORKING ? "day" : policy.getEnteredUnit() == DeadlineUnit.HOURS_WORKING ? "working hour" : "hour";
        return "Within " + policy.getEnteredValue() + " " + unit + (policy.getEnteredValue() == 1 ? "" : "s");
    }

    /** dueAt is null when UIR must work it out. */
    public TicketDeadline start(Ticket ticket, Priority priority, Instant dueAt, AppUser by, Instant now, String reason) {
        ClockType clock = policies.findById(priority).orElseThrow().getClockType();
        Instant due = dueAt == null ? suggest(priority, now).orElseThrow(() -> broken("Please choose a date for a ticket with low priority.")) : dueAt;
        if (!due.isAfter(now)) {
            throw broken("The deadline must be in the future.");
        }
        // The calendar goes day by day, so a date in the year 9999 would block the server.
        if (due.isAfter(now.plus(FARTHEST))) {
            throw broken("The deadline can be at most one year from now.");
        }
        WorkCalendar calendar = calendar();
        Duration target = clock == ClockType.CALENDAR ? Duration.between(now, due) : calendar.workingBetween(now, due);
        TicketDeadline row = new TicketDeadline();
        row.setTicket(ticket);
        row.setCycleNo(deadlines.lastCycle(ticket.getId()) + 1);
        row.setPriority(priority);
        row.setClockType(clock);
        row.setStartedAt(now);
        row.setRemind50At(notAfter(due, after(clock, calendar, now, target.dividedBy(2))));
        row.setRemind75At(notAfter(due, after(clock, calendar, now, target.multipliedBy(3).dividedBy(4))));
        row.setDueAt(due);
        row.setCreatedBy(by);
        row.setChangeReason(reason);
        deadlines.saveAndFlush(row);
        ticket.setPriority(priority);
        ticket.setDueAt(due);
        return row;
    }

    /** A new date for the same work. The old row stays as REPLACED, or as MISSED when it was late already (6.3). */
    public void move(Ticket ticket, Instant dueAt, AppUser by, Instant now, String reason) {
        end(ticket, now, DeadlineState.REPLACED);
        start(ticket, ticket.getPriority() == null ? ticket.getReportedUrgency() : ticket.getPriority(), dueAt, by, now, reason);
    }

    /** For example "Sun, 3 Jan, 5:00 pm", in the time of the office. */
    public String dateText(Instant time) {
        return DateTimeFormatter.ofPattern("EEE, d MMM, h:mm a", Locale.ENGLISH).withZone(settings.zone()).format(time).replace("AM", "am").replace("PM", "pm");
    }

    /** The work is done: in time or not. Without an active deadline, nothing happens. */
    public void finish(Ticket ticket, Instant now) {
        end(ticket, now, DeadlineState.MET);
        ticket.setDueAt(null);
    }

    /** The ticket goes back, so this deadline does not count any more. */
    public void cancel(Ticket ticket, Instant now) {
        end(ticket, now, DeadlineState.CANCELLED);
        ticket.setDueAt(null);
        ticket.setPriority(null);
    }

    private void end(Ticket ticket, Instant now, DeadlineState inTime) {
        deadlines.lockActive(ticket.getId()).ifPresent(row -> {
            row.setState(lateAt(row, now) ? DeadlineState.MISSED : inTime);
            row.setEndedAt(now);
            deadlines.flush();
        });
    }

    /** Datasoft waits for the client, so the time does not run. */
    public void pause(Ticket ticket, Instant now) {
        deadlines.lockActive(ticket.getId()).ifPresent(row -> row.setPausedAt(now));
    }

    /** Every time that is not used yet moves by the time that was left (6.3). When it was late already, only the last warning moves. */
    public void resume(Ticket ticket, Instant now) {
        deadlines.lockActive(ticket.getId()).filter(row -> row.getPausedAt() != null).ifPresent(row -> {
            Instant stopped = row.getPausedAt();
            WorkCalendar calendar = calendar();
            if (!lateAt(row, now)) {
                row.setDueAt(moved(row.getClockType(), calendar, row.getDueAt(), stopped, now));
                row.setRemind75At(moved(row.getClockType(), calendar, row.getRemind75At(), stopped, now));
                row.setRemind50At(moved(row.getClockType(), calendar, row.getRemind50At(), stopped, now));
                ticket.setDueAt(row.getDueAt());
            }
            if (row.getEscalateAt() != null && row.getEscalatedAt() == null) {
                // Always working time, also for a critical ticket (D10).
                row.setEscalateAt(moved(ClockType.WORKING, calendar, row.getEscalateAt(), stopped, now));
            }
            row.setPausedAt(null);
        });
    }

    private static Instant moved(ClockType clock, WorkCalendar calendar, Instant time, Instant stopped, Instant now) {
        if (!time.isAfter(stopped)) {
            return time;
        }
        Duration left = clock == ClockType.CALENDAR ? Duration.between(stopped, time) : calendar.workingBetween(stopped, time);
        Instant next = after(clock, calendar, now, left);
        // A date outside the working hours has less working time than it looks. It never comes earlier than before.
        return next.isBefore(time) ? time : next;
    }

    /** While the clock is stopped, the time does not run. */
    public static boolean lateAt(TicketDeadline row, Instant now) {
        return (row.getPausedAt() == null ? now : row.getPausedAt()).isAfter(row.getDueAt());
    }

    public static boolean nearAt(TicketDeadline row, Instant now) {
        return !(row.getPausedAt() == null ? now : row.getPausedAt()).isBefore(row.getRemind75At()) && !lateAt(row, now);
    }

    /** When a solved ticket closes by itself. */
    public void startClosing(Ticket ticket, Instant now) {
        WorkCalendar calendar = calendar();
        ticket.setCloseRemindAt(calendar.addWorkingDays(now, settings.number(Setting.CLOSE_REMIND_WORKING_DAYS)));
        ticket.setAutoCloseAt(calendar.addWorkingDays(now, settings.number(Setting.CLOSE_AUTO_WORKING_DAYS)));
    }

    private static Instant after(ClockType clock, WorkCalendar calendar, Instant start, Duration amount) {
        return clock == ClockType.CALENDAR ? start.plus(amount) : calendar.addWorking(start, amount);
    }

    private static Instant notAfter(Instant due, Instant time) {
        return time.isAfter(due) ? due : time;
    }

    private static ApiException broken(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }
}
