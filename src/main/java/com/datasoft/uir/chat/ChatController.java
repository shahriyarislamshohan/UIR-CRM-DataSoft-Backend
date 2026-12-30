package com.datasoft.uir.chat;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.file.FileView;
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

/** UC21. Built in phase 10. */
@RestController
@RequestMapping("/api/v1")
public class ChatController {

    @GetMapping("/chats")
    PageResponse<ChatRow> chats(@Valid @ParameterObject PageQuery paging) {
        throw notBuiltYet();
    }

    @GetMapping("/tickets/{ticketNo}/chats/{channel}/messages")
    MessagePage messages(
            @PathVariable String ticketNo,
            @PathVariable ChatChannel channel,
            @RequestParam(required = false) Long beforeId) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/chats/{channel}/messages")
    MessageView sendMessage(
            @PathVariable String ticketNo,
            @PathVariable ChatChannel channel,
            @Valid @RequestBody SendMessageRequest request) {
        throw notBuiltYet();
    }

    @PutMapping("/chat-messages/{id}")
    MessageView editMessage(@PathVariable long id, @Valid @RequestBody EditMessageRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/tickets/{ticketNo}/chats/{channel}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markChatRead(@PathVariable String ticketNo, @PathVariable ChatChannel channel, @Valid @RequestBody ReadRequest request) {
        throw notBuiltYet();
    }

    @PostMapping("/admin/tickets/{ticketNo}/chats/{channel}/open")
    MessagePage openPrivateChat(
            @PathVariable String ticketNo,
            @PathVariable ChatChannel channel,
            @Valid @RequestBody OpenChatRequest request) {
        throw notBuiltYet();
    }

    record ChatRow(String ticketNo, String title, ChatChannel channel, String withName, String lastMessage, Instant lastMessageAt, int unread) {
    }

    record MessageView(long id, String senderName, boolean fromMe, String text, List<FileView> files, Instant createdAt, Instant editedAt,
            boolean canEdit) {
    }

    record MessagePage(List<MessageView> messages, boolean hasOlder, boolean canWrite) {
    }

    /** clientMessageId stops double messages: the same id always gives the first message. */
    record SendMessageRequest(@NotNull UUID clientMessageId, @NotBlank @Size(max = 5000) String text,
            @Size(max = 10) List<@NotNull Long> fileIds) {
    }

    record EditMessageRequest(@NotBlank @Size(max = 5000) String text) {
    }

    record ReadRequest(@NotNull Long lastReadMessageId) {
    }

    record OpenChatRequest(@NotBlank @Size(max = 1000) String reason) {
    }
}
