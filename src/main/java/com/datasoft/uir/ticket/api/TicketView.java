package com.datasoft.uir.ticket.api;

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
        @JsonSubTypes.Type(value = DeveloperTicketView.class, name = "DEVELOPER")})
public sealed interface TicketView permits ClientTicketView, DatasoftTicketView, PmTicketView, DeveloperTicketView {

    String ticketNo();

    long version();

    /** The buttons to show. The page does not work this out by itself. */
    List<TicketAction> availableActions();

    record Question(long id, String question, Instant askedAt, String answer, Instant answeredAt, List<FileView> files) {
    }

    record ReturnInfo(String reason, Instant returnedAt, List<FileView> files) {
    }

    record DisputeInfo(DisputeStage stage, boolean continueWork, String clientReason, Instant openedAt, ProblemOwner pmOpinionOwner,
            String pmOpinion, String recheckNote, ProblemOwner proposedOwner, String proposedNote, String proposedByName,
            boolean canConfirm, ProblemOwner finalOwner, String finalNote, List<FileView> files) {
    }

    record Note(long id, String authorName, String text, Instant createdAt) {
    }

    record Rating(int stars, String comment, Instant ratedAt) {
    }
}
