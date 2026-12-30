package com.datasoft.uir.ticket.action;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.client.ClientProduct;
import com.datasoft.uir.client.ClientProductRepository;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.file.Attachment;
import com.datasoft.uir.file.FileService;
import com.datasoft.uir.notification.NotificationLevel;
import com.datasoft.uir.notification.NotificationType;
import com.datasoft.uir.notification.Notifier;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.access.TicketAccess;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.datasoft.uir.ticket.domain.TicketDraftRepository;
import com.datasoft.uir.ticket.domain.TicketRepository;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A new ticket (UC7). */
@Service
@Transactional
public class SubmitService {

    private final TicketRepository tickets;
    private final TicketDraftRepository drafts;
    private final TicketAccess access;
    private final ClientProductRepository products;
    private final AppUserRepository users;
    private final Backups backups;
    private final FileService files;
    private final Notifier notifier;
    private final SettingsService settings;
    private final JdbcClient jdbc;
    private final EntityManager em;
    private final Clock clock;

    public SubmitService(TicketRepository tickets, TicketDraftRepository drafts, TicketAccess access, ClientProductRepository products,
            AppUserRepository users, Backups backups, FileService files, Notifier notifier, SettingsService settings, JdbcClient jdbc,
            EntityManager em, Clock clock) {
        this.tickets = tickets;
        this.drafts = drafts;
        this.access = access;
        this.products = products;
        this.users = users;
        this.backups = backups;
        this.files = files;
        this.notifier = notifier;
        this.settings = settings;
        this.jdbc = jdbc;
        this.em = em;
        this.clock = clock;
    }

    /** draftId and linkedTicketNo can be null. */
    public record NewTicket(long productId, String title, String description, Priority urgency, Instant issueStartedAt, List<Long> fileIds,
            Long draftId, String linkedTicketNo) {
    }

    public String submit(CurrentUser me, NewTicket asked) {
        AppUser reporter = users.findById(me.id()).orElseThrow();
        // The Overall Administrator has every right, but belongs to no company.
        if (reporter.getRole() != Role.ROOT_USER) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Only a Root User can report a problem.");
        }
        ClientProduct product = products.findById(asked.productId())
                .filter(row -> row.isActive() && row.getClient().getId().equals(me.clientId())).orElseThrow(() -> broken("Please choose a product from the list."));
        Instant now = clock.instant();
        if (asked.issueStartedAt() != null && asked.issueStartedAt().isAfter(now.plus(Duration.ofMinutes(5)))) {
            throw broken("The problem cannot start in the future.");
        }
        if (asked.issueStartedAt() != null && asked.issueStartedAt().isBefore(now.minus(Duration.ofDays(3660)))) {
            throw broken("Please check when it started.");
        }
        AppUser supervisor = supervisorOf(reporter);
        Ticket ticket = new Ticket();
        ticket.setClient(reporter.getClient());
        ticket.setClientProduct(product);
        ticket.setTitle(asked.title().strip());
        ticket.setDescription(asked.description().strip());
        ticket.setReportedUrgency(asked.urgency());
        ticket.setIssueStartedAt(asked.issueStartedAt());
        ticket.setStatus(TicketStatus.NEW);
        ticket.setReporter(reporter);
        ticket.setSupervisor(supervisor);
        ticket.setSubmittedAt(now);
        ticket.setWaitingSince(now);
        Reader reader = access.reader(me);
        if (asked.linkedTicketNo() != null && !asked.linkedTicketNo().isBlank()) {
            ticket.setLinkedTicket(access.find(reader, asked.linkedTicketNo().strip()));
        }
        List<Attachment> taken = files.take(asked.fileIds(), me.id());
        // The last step before the save: all other new tickets wait for this number.
        ticket.setTicketNo(nextNumber(now));
        tickets.saveAndFlush(ticket);
        files.attachToTicket(taken, ticket);
        if (asked.draftId() != null) {
            drafts.findById(asked.draftId()).filter(draft -> draft.getOwner().getId().equals(me.id())).ifPresent(drafts::delete);
        }
        Step step = new Step(em, notifier, TicketAction.SUBMIT, ticket, reader, reporter, now, null);
        step.history(Visibility.BOTH, Texts.all("Reported the problem"));
        boolean critical = asked.urgency() == Priority.CRITICAL;
        notifier.tell(supervisor, me.id(), critical ? NotificationType.CRITICAL_TICKET : NotificationType.NEEDS_ME,
                critical ? NotificationLevel.CRITICAL : NotificationLevel.IMPORTANT, ticket,
                "New ticket from " + reporter.getFullName() + ": " + ticket.getTicketNo(), ticket.getTitle());
        em.flush();
        return ticket.getTicketNo();
    }

    /** The linked supervisor, or the backup during leave (D1). */
    private AppUser supervisorOf(AppUser reporter) {
        AppUser linked = reporter.getSupervisor();
        if (linked == null) {
            throw noSupervisor();
        }
        AppUser found = users.backupOnLeave(linked.getId(), backups.today()).orElse(linked);
        // Read again and hold: nobody can turn this account off before the ticket is saved.
        return users.hold(found.getId()).filter(user -> user.getStatus() != UserStatus.DEACTIVATED).orElseThrow(SubmitService::noSupervisor);
    }

    private static ApiException noSupervisor() {
        return broken("Your account has no supervisor. Please ask your administrator to choose one.");
    }

    /** Both statements use the connection of this transaction (7.7). */
    private String nextNumber(Instant now) {
        int year = now.atZone(settings.zone()).getYear();
        jdbc.sql("INSERT INTO ticket_sequence (seq_year, last_number) VALUES (?, LAST_INSERT_ID(1)) "
                + "ON DUPLICATE KEY UPDATE last_number = LAST_INSERT_ID(last_number + 1)").param(year).update();
        long number = jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
        return String.format("UIR-%d-%05d", year, number);
    }

    private static ApiException broken(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }
}
