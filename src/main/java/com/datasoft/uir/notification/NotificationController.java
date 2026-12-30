package com.datasoft.uir.notification;

import static com.datasoft.uir.common.error.ApiException.notBuiltYet;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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

/** UC22. Built in phase 9. */
@RestController
@RequestMapping("/api/v1")
public class NotificationController {

    @GetMapping("/notifications")
    NotificationPage notifications(@RequestParam(required = false) Long beforeId) {
        throw notBuiltYet();
    }

    @GetMapping("/notifications/unread-count")
    UnreadCount unreadCount() {
        throw notBuiltYet();
    }

    @PostMapping("/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markRead(@PathVariable long id) {
        throw notBuiltYet();
    }

    @PostMapping("/notifications/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markAllRead() {
        throw notBuiltYet();
    }

    @GetMapping("/notification-preferences")
    List<PreferenceView> preferences() {
        throw notBuiltYet();
    }

    @PutMapping("/notification-preferences")
    List<PreferenceView> changePreferences(@Valid @RequestBody PreferencesRequest request) {
        throw notBuiltYet();
    }

    record NotificationView(long id, NotificationLevel level, String title, String text, String ticketNo, int count, boolean read,
            Instant updatedAt) {
    }

    record NotificationPage(List<NotificationView> notifications, boolean hasOlder) {
    }

    record UnreadCount(int unread) {
    }

    /** locked: always on, for critical tickets and missed deadlines. */
    record PreferenceView(String group, String label, boolean inApp, boolean email, boolean inAppLocked, boolean emailLocked) {
    }

    record PreferenceChange(@NotBlank String group, @NotNull Boolean inApp, @NotNull Boolean email) {
    }

    record PreferencesRequest(@NotEmpty List<@NotNull @Valid PreferenceChange> groups) {
    }
}
