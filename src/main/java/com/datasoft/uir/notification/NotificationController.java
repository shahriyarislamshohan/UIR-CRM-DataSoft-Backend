package com.datasoft.uir.notification;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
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

/** UC22. */
@RestController
@RequestMapping("/api/v1")
public class NotificationController {

    private final Inbox inbox;
    private final Preferences preferences;

    public NotificationController(Inbox inbox, Preferences preferences) {
        this.inbox = inbox;
        this.preferences = preferences;
    }

    @GetMapping("/notifications")
    NotificationPage notifications(@Me CurrentUser me, @RequestParam(required = false) Long beforeId) {
        return inbox.page(me, beforeId);
    }

    @GetMapping("/notifications/unread-count")
    UnreadCount unreadCount(@Me CurrentUser me) {
        return inbox.unread(me);
    }

    @PostMapping("/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markRead(@Me CurrentUser me, @PathVariable long id) {
        inbox.read(me, id);
    }

    /** until: the newest line on the page. What came later was not seen. ticketNo: only the lines of this ticket, because it is open now. */
    @PostMapping("/notifications/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markAllRead(@Me CurrentUser me, @RequestParam(required = false) Instant until, @RequestParam(required = false) String ticketNo) {
        inbox.readAll(me, until, ticketNo);
    }

    @GetMapping("/notification-preferences")
    List<PreferenceView> preferences(@Me CurrentUser me) {
        return preferences.of(me);
    }

    @PutMapping("/notification-preferences")
    List<PreferenceView> changePreferences(@Me CurrentUser me, @Valid @RequestBody PreferencesRequest request) {
        return preferences.change(me, request.groups());
    }

    record NotificationView(long id, @NotNull NotificationLevel level, @NotNull String title, String text, String ticketNo, int count, boolean read,
            @NotNull Instant updatedAt) {
    }

    record NotificationPage(List<NotificationView> notifications, boolean hasOlder) {
    }

    record UnreadCount(int unread) {
    }

    /** locked: always on, or for email always off, because small updates go by no email. sms: only critical ones, when it is switched on. */
    record PreferenceView(@NotNull NotificationType group, @NotNull String label, boolean inApp, boolean email, boolean inAppLocked, boolean emailLocked, boolean sms) {
    }

    record PreferenceChange(@NotNull NotificationType group, @NotNull Boolean inApp, @NotNull Boolean email) {
    }

    record PreferencesRequest(@NotEmpty List<@NotNull @Valid PreferenceChange> groups) {
    }
}
