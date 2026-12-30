package com.datasoft.uir.ticket.api;

import com.datasoft.uir.deadline.DeadlineService;
import com.datasoft.uir.deadline.TicketDeadline;
import com.datasoft.uir.deadline.TicketDeadlineRepository;
import com.datasoft.uir.dispute.DisputeStage;
import com.datasoft.uir.dispute.TicketDispute;
import com.datasoft.uir.dispute.TicketDisputeRepository;
import com.datasoft.uir.file.Attachment;
import com.datasoft.uir.file.AttachmentOwner;
import com.datasoft.uir.file.AttachmentRepository;
import com.datasoft.uir.file.FileService;
import com.datasoft.uir.file.FileView;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.action.ActionRules;
import com.datasoft.uir.ticket.api.TicketView.ClientDispute;
import com.datasoft.uir.ticket.api.TicketView.DatasoftDispute;
import com.datasoft.uir.ticket.api.TicketView.Note;
import com.datasoft.uir.ticket.api.TicketView.Question;
import com.datasoft.uir.ticket.api.TicketView.Rating;
import com.datasoft.uir.ticket.api.TicketView.ReturnInfo;
import com.datasoft.uir.ticket.domain.ActorRole;
import com.datasoft.uir.ticket.domain.InfoRequestKind;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAssignment;
import com.datasoft.uir.ticket.domain.TicketAssignmentRepository;
import com.datasoft.uir.ticket.domain.TicketInfoRequest;
import com.datasoft.uir.ticket.domain.TicketInfoRequestRepository;
import com.datasoft.uir.ticket.domain.TicketNote;
import com.datasoft.uir.ticket.domain.TicketNoteRepository;
import com.datasoft.uir.ticket.domain.TicketRatingRepository;
import com.datasoft.uir.ticket.domain.TicketReturn;
import com.datasoft.uir.ticket.domain.TicketReturnRepository;
import com.datasoft.uir.ticket.domain.TicketRoute;
import com.datasoft.uir.ticket.domain.Visibility;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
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
    private final TicketDisputeRepository disputes;
    private final TicketReturnRepository returns;
    private final TicketAssignmentRepository assignments;
    private final TicketRatingRepository ratings;
    private final Clock clock;

    TicketViewMapper(ActionRules rules, TicketDeadlineRepository deadlines, TicketInfoRequestRepository questions, TicketNoteRepository notes,
            AttachmentRepository files, TicketDisputeRepository disputes, TicketReturnRepository returns, TicketAssignmentRepository assignments,
            TicketRatingRepository ratings, Clock clock) {
        this.rules = rules;
        this.deadlines = deadlines;
        this.questions = questions;
        this.notes = notes;
        this.files = files;
        this.disputes = disputes;
        this.returns = returns;
        this.assignments = assignments;
        this.ratings = ratings;
        this.clock = clock;
    }

    TicketView view(Ticket ticket, Reader reader) {
        return switch (reader.role()) {
            case ROOT_USER, CLIENT_SUPERVISOR, INTERNAL_SOLVER, CLIENT_ADMIN -> forClient(ticket, reader);
            case OVERALL_ADMIN -> forOverallAdmin(ticket, reader);
            case ISSUE_ANALYZER, DATASOFT_ADMIN -> forDatasoft(ticket, reader);
            case PROJECT_MANAGER -> forPm(ticket, reader);
            case DEVELOPER -> forDeveloper(ticket, reader);
        };
    }

    /** What every reader may know. */
    private record Common(Priority priority, Instant dueAt, String reason, boolean stopped, boolean late, boolean near, List<TicketInfoRequest> questions,
            Map<Long, List<FileView>> answerFiles, List<FileView> files, TicketDispute dispute, TicketReturn returned) {

        boolean adminsDecide() {
            return dispute != null && dispute.getStage() == DisputeStage.ADMIN_DECISION;
        }

        boolean reporterIsAsked() {
            return questions.stream().anyMatch(row -> row.getKind() == InfoRequestKind.REPORTER && row.getAnsweredAt() == null);
        }

        List<Question> questions(boolean reporter, boolean client) {
            return questions.stream().filter(row -> row.getKind() == InfoRequestKind.REPORTER ? reporter : client)
                    .map(row -> new Question(row.getId(), row.getKind(), row.getQuestion(), row.getAskedAt(), row.getAnswer(), row.getAnsweredAt(),
                            answerFiles.getOrDefault(row.getId(), List.of()))).toList();
        }
    }

    /** The deadline of work inside the client's office is not for Datasoft (4.4), also when the ticket was there before. */
    private Common common(Ticket ticket, Reader reader) {
        Instant now = clock.instant();
        boolean hidden = ticket.getRoute() == TicketRoute.INTERNAL && !reader.ofClient() && !reader.isOverallAdmin();
        TicketDeadline deadline = hidden ? null : deadlines.active(List.of(ticket.getId())).stream().findFirst().orElse(null);
        Map<Long, List<FileView>> answers = files.ofTicket(ticket.getId(), List.of(AttachmentOwner.INFO)).stream()
                .collect(Collectors.groupingBy(row -> row.getInfoRequest().getId(), Collectors.mapping(FileService::view, Collectors.toList())));
        List<Attachment> own = files.ofTicket(ticket.getId(), List.of(AttachmentOwner.TICKET));
        return new Common(ticket.getPriority() == null ? ticket.getReportedUrgency() : ticket.getPriority(),
                hidden ? null : ticket.getDueAt(), deadline == null ? null : deadline.getChangeReason(), deadline != null && deadline.getPausedAt() != null,
                deadline != null && DeadlineService.lateAt(deadline, now), deadline != null && DeadlineService.nearAt(deadline, now),
                questions.ofTicket(ticket.getId()), answers, own.stream().map(FileService::view).toList(),
                disputes.ofTicket(ticket.getId()).orElse(null), returns.newest(ticket.getId()).orElse(null));
    }

    /** withFiles is false for a Root User, an Internal Solver and a developer (11.2). */
    private ReturnInfo returned(Common c, boolean withFiles) {
        return c.returned() == null ? null : new ReturnInfo(c.returned().getReason(), c.returned().getReturnedAt(),
                withFiles ? files(c.returned().getTicket(), AttachmentOwner.RETURN, row -> row.getTicketReturn().getId().equals(c.returned().getId())) : List.of());
    }

    private List<FileView> files(Ticket ticket, AttachmentOwner owner, Predicate<Attachment> which) {
        return files.ofTicket(ticket.getId(), List.of(owner)).stream().filter(which).map(FileService::view).toList();
    }

    /** Who proposed it, with a name that this reader may see. */
    private static String proposer(TicketDispute row, Reader reader) {
        return row.getProposedBy() == null ? null : People.actor(row.getProposedBy(), ActorRole.of(row.getProposedBy().getRole()), row.getTicket(), reader);
    }

    private ClientDispute forClient(TicketDispute row, Reader reader, boolean leads) {
        return row == null ? null : new ClientDispute(row.getStage(), row.isContinueWork(), row.getClientReason(), row.getOpenedAt(),
                leads ? row.getProposedOwner() : null, leads ? row.getProposedNote() : null, leads ? proposer(row, reader) : null, row.getFinalOwner(),
                // The Analyzer writes the note of a recheck for colleagues. Only a decision of both administrators is for the client.
                leads && row.getProposedAt() != null ? row.getFinalNote() : null,
                leads ? files(row.getTicket(), AttachmentOwner.DISPUTE, file -> true) : List.of());
    }

    private DatasoftDispute forDatasoft(TicketDispute row, Reader reader) {
        return row == null ? null : new DatasoftDispute(row.getStage(), row.isContinueWork(), row.getClientReason(), row.getOpenedAt(), row.getProposedOwner(),
                row.getProposedNote(), proposer(row, reader), row.getFinalOwner(), row.getFinalNote(),
                files(row.getTicket(), AttachmentOwner.DISPUTE, file -> true), name(row.getRecheckPm()), row.getPmOpinionOwner(), row.getPmOpinion(), row.getRecheckNote());
    }

    /** Datasoft sees no question of the supervisor to the Root User, and no work inside the office (4.4). */
    private static String solutionForDatasoft(Ticket ticket) {
        return ticket.getRoute() == TicketRoute.INTERNAL ? null : ticket.getSolutionNote();
    }

    private DatasoftTicketView forDatasoft(Ticket ticket, Reader reader) {
        Common c = common(ticket, reader);
        return new DatasoftTicketView(ticket.getTicketNo(), ticket.getTitle(), ticket.getClientProduct().getName(), ticket.getClient().getName(), ticket.getStatus(),
                c.priority(), ticket.getPriority() != null, c.dueAt(), c.reason(), c.stopped(), c.late(), c.near(),
                People.withNow(ticket, false, c.adminsDecide(), reader), ticket.getUpdatedAt(), ticket.getVersion(), ticket.getDescription(),
                ticket.getReportedUrgency(), ticket.getIssueStartedAt(), ticket.getSubmittedAt(), ticket.getReporter().getFullName(), c.files(),
                c.questions(false, true), returned(c, true), forDatasoft(c.dispute(), reader), ticket.getHoldReasonCode(), solutionForDatasoft(ticket),
                ticket.getCloseReason(), linkedForDatasoft(ticket), ratingForDatasoft(ticket), notes(ticket, reader, Visibility.DATASOFT, Visibility.BOTH), ticket.getDatasoftSummary(),
                ticket.getRoute(), name(ticket.getAnalyzer()), name(ticket.getPm()), name(ticket.getGeneralAdmin()),
                ticket.getTeam() == null ? null : ticket.getTeam().getName(), rules.available(reader, ticket));
    }

    private PmTicketView forPm(Ticket ticket, Reader reader) {
        Common c = common(ticket, reader);
        // A PM who is only asked for an opinion leads another team, so the names of the developers are not for them (4.4).
        boolean leads = reader.seesDevelopersOf(ticket);
        Visibility[] kinds = leads ? new Visibility[] {Visibility.DATASOFT, Visibility.PM_TEAM, Visibility.BOTH} : new Visibility[] {Visibility.DATASOFT, Visibility.BOTH};
        return new PmTicketView(ticket.getTicketNo(), ticket.getTitle(), ticket.getClientProduct().getName(), ticket.getClient().getName(), ticket.getStatus(),
                c.priority(), ticket.getPriority() != null, c.dueAt(), c.reason(), c.stopped(), c.late(), c.near(),
                withNow(People.withNow(ticket, false, c.adminsDecide(), reader), leads ? names(ticket) : List.of()), ticket.getUpdatedAt(), ticket.getVersion(), ticket.getDescription(),
                ticket.getReportedUrgency(), ticket.getIssueStartedAt(), ticket.getSubmittedAt(), ticket.getReporter().getFullName(), c.files(),
                c.questions(false, true), returned(c, true), forDatasoft(c.dispute(), reader), ticket.getHoldReasonCode(), solutionForDatasoft(ticket),
                ticket.getCloseReason(), linkedForDatasoft(ticket), ratingForDatasoft(ticket), notes(ticket, reader, kinds), ticket.getDatasoftSummary(), ticket.getRoute(),
                name(ticket.getAnalyzer()), name(ticket.getPm()), name(ticket.getGeneralAdmin()), ticket.getTeam() == null ? null : ticket.getTeam().getName(),
                ticket.isPmCheckPending(), leads ? assignees(ticket) : List.of(), rules.available(reader, ticket));
    }

    private List<PmTicketView.Assignee> assignees(Ticket ticket) {
        return assignments.active(ticket.getId()).stream().map(row -> new PmTicketView.Assignee(row.getId(), row.getDeveloper().getId(), row.getDeveloper().getFullName(),
                row.getWorkStatus(), row.getPendingReasonCode(), row.getPendingNote(), row.getDoneNote(), row.getAssignedAt())).toList();
    }

    /** "Development team" with the names, only for the readers who may know them (4.4). */
    private static String withNow(String known, List<String> developers) {
        return known.equals(People.DEVELOPERS) && !developers.isEmpty() ? String.join(" and ", developers) : known;
    }

    private List<String> names(Ticket ticket) {
        return assignments.active(ticket.getId()).stream().map(row -> row.getDeveloper().getFullName()).toList();
    }

    private DeveloperTicketView forDeveloper(Ticket ticket, Reader reader) {
        Common c = common(ticket, reader);
        List<TicketAssignment> all = assignments.active(ticket.getId());
        List<TicketAssignment> works = reader.worksOf(all);
        TicketAssignment mine = works.getFirst();
        return new DeveloperTicketView(ticket.getTicketNo(), ticket.getTitle(), ticket.getClientProduct().getName(), ticket.getClient().getName(), ticket.getStatus(),
                c.priority(), ticket.getPriority() != null, c.dueAt(), c.reason(), c.stopped(), c.late(), c.near(),
                withNow(People.withNow(ticket, false, c.adminsDecide(), reader), List.of(mine.getDeveloper().getFullName())), ticket.getUpdatedAt(), ticket.getVersion(), ticket.getDescription(),
                ticket.getReportedUrgency(), ticket.getIssueStartedAt(), ticket.getSubmittedAt(), ticket.getReporter().getFullName(), c.files(),
                c.questions(false, true), ticket.getHoldReasonCode(), solutionForDatasoft(ticket), ticket.getCloseReason(), linkedForDatasoft(ticket), ratingForDatasoft(ticket),
                ownNotes(ticket, reader), ticket.getDatasoftSummary(), name(ticket.getPm()), mine.getWorkStatus(), mine.getPendingReasonCode(),
                mine.getPendingNote(), mine.getDoneNote(),
                works.stream().map(row -> new DeveloperTicketView.OwnWork(row.getId(), !row.getDeveloper().getId().equals(reader.me().id()), row.getWorkStatus())).toList(),
                all.size() > 1, rules.available(reader, ticket));
    }

    /** Notes of the PM team: only the own ones and those of the PM. Notes of other developers would show their names (4.4). */
    private List<Note> ownNotes(Ticket ticket, Reader reader) {
        return notes.ofTicket(ticket.getId(), List.of(Visibility.DATASOFT, Visibility.PM_TEAM, Visibility.BOTH)).stream()
                .filter(note -> note.getVisibility() != Visibility.PM_TEAM || note.getAuthorRole() != ActorRole.DEVELOPER || reader.is(note.getAuthor()))
                .map(note -> note(note, ticket, reader)).toList();
    }

    private List<Note> notes(Ticket ticket, Reader reader, Visibility... kinds) {
        return notes.ofTicket(ticket.getId(), List.of(kinds)).stream()
                .map(note -> note(note, ticket, reader)).toList();
    }

    private static Note note(TicketNote note, Ticket ticket, Reader reader) {
        return new Note(note.getId(), People.actor(note.getAuthor(), note.getAuthorRole(), ticket, reader), note.getBody(), note.getCreatedAt());
    }

    private static String name(AppUser user) {
        return user == null ? null : user.getFullName();
    }

    /** Datasoft must not learn the number of a ticket that was never sent (4.2, rule 4). */
    static String linkedForDatasoft(Ticket ticket) {
        return ticket.getLinkedTicket() == null || ticket.getLinkedTicket().getSentToDatasoftAt() == null ? null : linked(ticket);
    }

    private Rating rating(Ticket ticket) {
        return ratings.findById(ticket.getId()).map(row -> new Rating(row.getStars(), row.getComment(), row.getRatedAt())).orElse(null);
    }

    /** Stars for work inside the office are not for Datasoft, also when the ticket comes later (4.4). */
    private Rating ratingForDatasoft(Ticket ticket) {
        Rating rating = ticket.getRoute() == TicketRoute.INTERNAL ? null : rating(ticket);
        return rating == null || rating.ratedAt().isBefore(ticket.getSentToDatasoftAt()) ? null : rating;
    }

    private static String linked(Ticket ticket) {
        return ticket.getLinkedTicket() == null ? null : ticket.getLinkedTicket().getTicketNo();
    }

    private ClientTicketView forClient(Ticket ticket, Reader reader) {
        Common c = common(ticket, reader);
        boolean reporter = reader.role() == Role.ROOT_USER;
        boolean leads = reader.role() == Role.CLIENT_SUPERVISOR || reader.role() == Role.CLIENT_ADMIN;
        return new ClientTicketView(ticket.getTicketNo(), ticket.getTitle(), ticket.getClientProduct().getName(), ticket.getClient().getName(), ticket.getStatus(),
                c.priority(), ticket.getPriority() != null, c.dueAt(), c.reason(), c.stopped(), c.late(), c.near(),
                People.withNow(ticket, c.reporterIsAsked(), c.adminsDecide(), reader), ticket.getUpdatedAt(), ticket.getVersion(), ticket.getDescription(),
                ticket.getReportedUrgency(), ticket.getIssueStartedAt(), ticket.getSubmittedAt(), ticket.getReporter().getFullName(), c.files(),
                c.questions(true, leads), returned(c, leads), forClient(c.dispute(), reader, leads), ticket.getHoldReasonCode(), ticket.getSolutionNote(), ticket.getCloseReason(), linked(ticket), rating(ticket),
                // The Root User sees that something happened, but not the notes (4.4).
                reporter ? List.of() : notes(ticket, reader, Visibility.CLIENT, Visibility.BOTH), ticket.getSupervisor().getFullName(), name(ticket.getInternalSolver()),
                reporter ? null : ticket.getHoldReasonText(), ticket.getInternalStartedAt() != null, ticket.getReporterFeedback(), ticket.getAutoCloseAt(),
                rules.available(reader, ticket));
    }

    private AdminTicketView forOverallAdmin(Ticket ticket, Reader reader) {
        Common c = common(ticket, reader);
        return new AdminTicketView(ticket.getTicketNo(), ticket.getTitle(), ticket.getClientProduct().getName(), ticket.getClient().getName(), ticket.getStatus(),
                c.priority(), ticket.getPriority() != null, c.dueAt(), c.reason(), c.stopped(), c.late(), c.near(),
                withNow(People.withNow(ticket, c.reporterIsAsked(), c.adminsDecide(), reader), names(ticket)), ticket.getUpdatedAt(), ticket.getVersion(), ticket.getDescription(),
                ticket.getReportedUrgency(), ticket.getIssueStartedAt(), ticket.getSubmittedAt(), ticket.getReporter().getFullName(), c.files(),
                c.questions(true, true), returned(c, true), forDatasoft(c.dispute(), reader), ticket.getHoldReasonCode(), ticket.getSolutionNote(), ticket.getCloseReason(), linked(ticket), rating(ticket),
                notes(ticket, reader, Visibility.values()), ticket.getDatasoftSummary(), ticket.getRoute(), name(ticket.getAnalyzer()), name(ticket.getPm()),
                name(ticket.getGeneralAdmin()), ticket.getTeam() == null ? null : ticket.getTeam().getName(), ticket.isPmCheckPending(), assignees(ticket),
                ticket.getSupervisor().getFullName(), name(ticket.getInternalSolver()), ticket.getHoldReasonText(), ticket.getInternalStartedAt() != null,
                ticket.getReporterFeedback(), ticket.getAutoCloseAt(), rules.available(reader, ticket));
    }
}
