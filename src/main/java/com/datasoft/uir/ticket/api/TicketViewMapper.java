package com.datasoft.uir.ticket.api;

import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.deadline.TicketDeadline;
import com.datasoft.uir.deadline.TicketDeadlineRepository;
import com.datasoft.uir.file.Attachment;
import com.datasoft.uir.file.AttachmentOwner;
import com.datasoft.uir.file.AttachmentRepository;
import com.datasoft.uir.file.FileService;
import com.datasoft.uir.file.FileView;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.action.ActionRules;
import com.datasoft.uir.ticket.api.TicketView.Note;
import com.datasoft.uir.ticket.api.TicketView.Question;
import com.datasoft.uir.ticket.domain.ActorRole;
import com.datasoft.uir.ticket.domain.InfoRequestKind;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketInfoRequest;
import com.datasoft.uir.ticket.domain.TicketInfoRequestRepository;
import com.datasoft.uir.ticket.domain.TicketNoteRepository;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Makes the record that fits to the reader (4.4). Every kind of reader has an own method, so a private field cannot slip in. */
@Component
class TicketViewMapper {

    private final ActionRules rules;
    private final TicketDeadlineRepository deadlines;
    private final TicketInfoRequestRepository questions;
    private final TicketNoteRepository notes;
    private final AttachmentRepository files;
    private final Clock clock;

    TicketViewMapper(ActionRules rules, TicketDeadlineRepository deadlines, TicketInfoRequestRepository questions, TicketNoteRepository notes,
            AttachmentRepository files, Clock clock) {
        this.rules = rules;
        this.deadlines = deadlines;
        this.questions = questions;
        this.notes = notes;
        this.files = files;
        this.clock = clock;
    }

    TicketView view(Ticket ticket, Reader reader) {
        return switch (reader.role()) {
            case ROOT_USER, CLIENT_SUPERVISOR, INTERNAL_SOLVER, CLIENT_ADMIN -> forClient(ticket, reader);
            case OVERALL_ADMIN -> forOverallAdmin(ticket, reader);
            // Datasoft sees tickets from phase 5 on. Before that, no ticket is sent.
            case ISSUE_ANALYZER, DATASOFT_ADMIN, PROJECT_MANAGER, DEVELOPER -> throw ApiException.notBuiltYet();
        };
    }

    /** What every reader may know. */
    private record Common(Priority priority, String reason, boolean stopped, boolean late, boolean near, List<TicketInfoRequest> questions,
            Map<Long, List<FileView>> answerFiles, List<FileView> files) {

        boolean reporterIsAsked() {
            return questions.stream().anyMatch(row -> row.getKind() == InfoRequestKind.REPORTER && row.getAnsweredAt() == null);
        }

        List<Question> questions(boolean reporter, boolean client) {
            return questions.stream().filter(row -> row.getKind() == InfoRequestKind.REPORTER ? reporter : client)
                    .map(row -> new Question(row.getId(), row.getKind(), row.getQuestion(), row.getAskedAt(), row.getAnswer(), row.getAnsweredAt(),
                            answerFiles.getOrDefault(row.getId(), List.of()))).toList();
        }
    }

    private Common common(Ticket ticket) {
        Instant now = clock.instant();
        TicketDeadline deadline = deadlines.active(List.of(ticket.getId())).stream().findFirst().orElse(null);
        Map<Long, List<FileView>> answers = files.ofTicket(ticket.getId(), List.of(AttachmentOwner.INFO)).stream()
                .collect(Collectors.groupingBy(row -> row.getInfoRequest().getId(), Collectors.mapping(FileService::view, Collectors.toList())));
        List<Attachment> own = files.ofTicket(ticket.getId(), List.of(AttachmentOwner.TICKET));
        return new Common(ticket.getPriority() == null ? ticket.getReportedUrgency() : ticket.getPriority(),
                deadline == null ? null : deadline.getChangeReason(), deadline != null && deadline.getPausedAt() != null,
                deadline != null && DeadlineService.lateAt(deadline, now), deadline != null && DeadlineService.nearAt(deadline, now),
                questions.ofTicket(ticket.getId()), answers, own.stream().map(FileService::view).toList());
    }

    private List<Note> notes(Ticket ticket, Reader reader, Visibility... kinds) {
        return notes.ofTicket(ticket.getId(), List.of(kinds)).stream()
                .map(note -> new Note(note.getId(), People.actor(note.getAuthor(), ActorRole.of(note.getAuthor().getRole()), reader), note.getBody(), note.getCreatedAt())).toList();
    }

    private static String name(AppUser user) {
        return user == null ? null : user.getFullName();
    }

    private static String linked(Ticket ticket) {
        return ticket.getLinkedTicket() == null ? null : ticket.getLinkedTicket().getTicketNo();
    }

    private ClientTicketView forClient(Ticket ticket, Reader reader) {
        Common c = common(ticket);
        boolean reporter = reader.role() == Role.ROOT_USER;
        boolean leads = reader.role() == Role.CLIENT_SUPERVISOR || reader.role() == Role.CLIENT_ADMIN;
        return new ClientTicketView(ticket.getTicketNo(), ticket.getTitle(), ticket.getClientProduct().getName(), ticket.getClient().getName(), ticket.getStatus(),
                c.priority(), ticket.getPriority() != null, ticket.getDueAt(), c.reason(), c.stopped(), c.late(), c.near(),
                People.withNow(ticket, c.reporterIsAsked(), reader), ticket.getUpdatedAt(), ticket.getVersion(), ticket.getDescription(),
                ticket.getReportedUrgency(), ticket.getIssueStartedAt(), ticket.getSubmittedAt(), ticket.getReporter().getFullName(), c.files(),
                c.questions(true, leads), null, null, ticket.getHoldReasonCode(), ticket.getSolutionNote(), ticket.getCloseReason(), linked(ticket), null,
                // The Root User sees that something happened, but not the notes (4.4).
                reporter ? List.of() : notes(ticket, reader, Visibility.CLIENT, Visibility.BOTH), ticket.getSupervisor().getFullName(), name(ticket.getInternalSolver()),
                reporter ? null : ticket.getHoldReasonText(), ticket.getInternalStartedAt() != null, ticket.getReporterFeedback(), ticket.getAutoCloseAt(),
                rules.available(reader, ticket));
    }

    private AdminTicketView forOverallAdmin(Ticket ticket, Reader reader) {
        Common c = common(ticket);
        return new AdminTicketView(ticket.getTicketNo(), ticket.getTitle(), ticket.getClientProduct().getName(), ticket.getClient().getName(), ticket.getStatus(),
                c.priority(), ticket.getPriority() != null, ticket.getDueAt(), c.reason(), c.stopped(), c.late(), c.near(),
                People.withNow(ticket, c.reporterIsAsked(), reader), ticket.getUpdatedAt(), ticket.getVersion(), ticket.getDescription(),
                ticket.getReportedUrgency(), ticket.getIssueStartedAt(), ticket.getSubmittedAt(), ticket.getReporter().getFullName(), c.files(),
                c.questions(true, true), null, null, ticket.getHoldReasonCode(), ticket.getSolutionNote(), ticket.getCloseReason(), linked(ticket), null,
                notes(ticket, reader, Visibility.values()), ticket.getDatasoftSummary(), ticket.getRoute(), name(ticket.getAnalyzer()), name(ticket.getPm()),
                name(ticket.getGeneralAdmin()), ticket.getTeam() == null ? null : ticket.getTeam().getName(), ticket.isPmCheckPending(), List.of(),
                ticket.getSupervisor().getFullName(), name(ticket.getInternalSolver()), ticket.getHoldReasonText(), ticket.getInternalStartedAt() != null,
                rules.available(reader, ticket));
    }
}
