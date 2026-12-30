package com.datasoft.uir.ticket.api;

import com.datasoft.uir.ticket.domain.InfoRequestKind;
import jakarta.validation.constraints.NotNull;
import com.datasoft.uir.dispute.DisputeStage;
import com.datasoft.uir.dispute.ProblemOwner;
import com.datasoft.uir.file.FileView;
import com.datasoft.uir.ticket.domain.TicketAction;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.time.Instant;
import java.util.List;

/** What one person sees of a ticket (4.4). There is one record for each kind of reader, so a private field cannot leak: it is not there. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "view")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ClientTicketView.class, name = "CLIENT"),
        @JsonSubTypes.Type(value = DatasoftTicketView.class, name = "DATASOFT"),
        @JsonSubTypes.Type(value = PmTicketView.class, name = "PM"),
        @JsonSubTypes.Type(value = DeveloperTicketView.class, name = "DEVELOPER"),
        @JsonSubTypes.Type(value = AdminTicketView.class, name = "ADMIN")})
public sealed interface TicketView permits ClientTicketView, DatasoftTicketView, PmTicketView, DeveloperTicketView,
        AdminTicketView {

    String ticketNo();

    long version();

    /** The buttons to show. The page does not work this out by itself. */
    List<TicketAction> availableActions();

    record Question(long id, @NotNull InfoRequestKind kind, @NotNull String question, @NotNull Instant askedAt, String answer, Instant answeredAt, List<FileView> files) {
    }

    record ReturnInfo(@NotNull String reason, @NotNull Instant returnedAt, List<FileView> files) {
    }

    /** For the client. The opinion of the PM and the note of the recheck are private notes of Datasoft, so they are not here. */
    record ClientDispute(@NotNull DisputeStage stage, boolean continueWork, @NotNull String clientReason, @NotNull Instant openedAt, ProblemOwner proposedOwner,
            String proposedNote, String proposedByName, ProblemOwner finalOwner, String finalNote, List<FileView> files) {
    }

    record DatasoftDispute(@NotNull DisputeStage stage, boolean continueWork, @NotNull String clientReason, @NotNull Instant openedAt, ProblemOwner proposedOwner,
            String proposedNote, String proposedByName, ProblemOwner finalOwner, String finalNote, List<FileView> files,
            String askedPmName, ProblemOwner pmOpinionOwner, String pmOpinion, String recheckNote) {
    }

    record Note(long id, @NotNull String authorName, @NotNull String text, @NotNull Instant createdAt) {
    }

    record Rating(int stars, String comment, Instant ratedAt) {
    }
}
