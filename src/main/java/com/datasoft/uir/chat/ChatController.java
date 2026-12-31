package com.datasoft.uir.chat;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.file.FileView;
import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** UC21. Reading a private chat as Overall Administrator (D8) is not built, because D8 is not confirmed. */
@RestController
@RequestMapping("/api/v1")
public class ChatController {

    private final ChatService service;

    public ChatController(ChatService service) {
        this.service = service;
    }

    @GetMapping("/chats")
    PageResponse<ChatRow> chats(@Me CurrentUser me, @Valid @ParameterObject PageQuery paging) {
        return service.chats(me, paging);
    }

    /** All chats of this ticket that the person is in, also without a message. */
    @GetMapping("/tickets/{ticketNo}/chats")
    List<ChatRow> chatsOfTicket(@Me CurrentUser me, @PathVariable String ticketNo) {
        return service.ofTicket(me, ticketNo);
    }

    @GetMapping("/tickets/{ticketNo}/chats/{channel}/messages")
    MessagePage messages(
            @Me CurrentUser me,
            @PathVariable String ticketNo,
            @PathVariable ChatChannel channel,
            @RequestParam(required = false) Long beforeId) {
        return service.page(me, ticketNo, channel, beforeId);
    }

    @PostMapping("/tickets/{ticketNo}/chats/{channel}/messages")
    MessageView sendMessage(
            @Me CurrentUser me,
            @PathVariable String ticketNo,
            @PathVariable ChatChannel channel,
            @Valid @RequestBody SendMessageRequest request) {
        return service.send(me, ticketNo, channel, request.clientMessageId(), request.text(), request.fileIds());
    }

    @PutMapping("/chat-messages/{id}")
    MessageView editMessage(@Me CurrentUser me, @PathVariable long id, @Valid @RequestBody EditMessageRequest request) {
        return service.edit(me, id, request.text());
    }

    @PostMapping("/tickets/{ticketNo}/chats/{channel}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markChatRead(@Me CurrentUser me, @PathVariable String ticketNo, @PathVariable ChatChannel channel, @Valid @RequestBody ReadRequest request) {
        service.markRead(me, ticketNo, channel, request.lastReadMessageId());
    }

    @PostMapping("/admin/tickets/{ticketNo}/chats/{channel}/open")
    MessagePage openPrivateChat(
            @PathVariable String ticketNo,
            @PathVariable ChatChannel channel,
            @Valid @RequestBody OpenChatRequest request) {
        throw notBuiltYet();
    }

    /** withName is already safe for the reader. withRole is null when nobody else is in the chat now. */
    record ChatRow(@NotNull String ticketNo, @NotNull String title, @NotNull ChatChannel channel, @NotNull String withName, String withRole, String lastMessage,
            boolean lastFromMe, Instant lastMessageAt, int unread) {
    }

    /**
     * senderName is already safe for the reader. developerNumber: only for developers, who never learn the names of each other. The same
     * person always has the same number in one ticket.
     */
    record MessageView(long id, @NotNull String senderName, @NotNull String senderRole, Integer developerNumber, boolean fromMe, @NotNull String text, List<FileView> files, @NotNull Instant createdAt, Instant editedAt,
            boolean canEdit) {
    }

    /** The oldest first. names: who can be mentioned with @. otherDevelopers: people without a name for this reader can read the chat too. */
    record MessagePage(List<MessageView> messages, boolean hasOlder, boolean canWrite, boolean closed, @NotNull String withName, String withRole, List<String> names,
            boolean otherDevelopers) {
    }

    /** clientMessageId stops double messages: the same id always gives the first message. */
    record SendMessageRequest(@NotNull UUID clientMessageId, @Size(max = 5000) String text,
            @Size(max = 10) List<@NotNull Long> fileIds) {
    }

    record EditMessageRequest(@NotBlank @Size(max = 5000) String text) {
    }

    record ReadRequest(@NotNull Long lastReadMessageId) {
    }

    record OpenChatRequest(@NotBlank @Size(max = 1000) String reason) {
    }
}
