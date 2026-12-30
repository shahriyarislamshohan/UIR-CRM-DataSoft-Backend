package com.datasoft.uir.notification;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.notification.NotificationController.NotificationPage;
import com.datasoft.uir.notification.NotificationController.NotificationView;
import com.datasoft.uir.notification.NotificationController.UnreadCount;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What is behind the bell. Every query has the id of the person who is logged in, so nobody can read or change the lines of others. */
@Service
@Transactional
public class Inbox {

    private static final int PAGE = 20;

    private final NotificationRepository rows;
    private final Clock clock;

    public Inbox(NotificationRepository rows, Clock clock) {
        this.rows = rows;
        this.clock = clock;
    }

    /** The newest first. A line that got news, for example one more chat message, is new again. */
    @Transactional(readOnly = true)
    public NotificationPage page(CurrentUser me, Long beforeId) {
        List<Notification> found = beforeId == null ? rows.newest(me.id(), PAGE + 1) : rows.olderThan(me.id(), beforeId, PAGE + 1);
        return new NotificationPage(found.stream().limit(PAGE).map(Inbox::view).toList(), found.size() > PAGE);
    }

    private static NotificationView view(Notification row) {
        return new NotificationView(row.getId(), row.getLevel(), row.getTitle(), row.getBody(), row.getTicket() == null ? null : row.getTicket().getTicketNo(), row.getGroupCount(),
                row.getReadAt() != null, row.getUpdatedAt());
    }

    @Transactional(readOnly = true)
    public UnreadCount unread(CurrentUser me) {
        return new UnreadCount(rows.countUnread(me.id()));
    }

    public void read(CurrentUser me, long id) {
        if (!rows.existsByIdAndUserId(id, me.id())) {
            throw new ApiException(ErrorCode.NOT_FOUND, "This notification does not exist.");
        }
        rows.markRead(id, me.id(), clock.instant());
    }

    /** With a ticket number: only the lines of this ticket, because the person has it open. Chat messages stay new until the chat is open. */
    public void readAll(CurrentUser me, Instant until, String ticketNo) {
        if (ticketNo == null) {
            // Nothing is newer than now. A time that MySQL cannot read must not reach it.
            Instant now = clock.instant();
            Instant last = until == null || until.isAfter(now) ? now : until;
            if (last.isAfter(Instant.EPOCH)) {
                rows.markAllRead(me.id(), last, now);
            }
        } else {
            rows.markTicketRead(me.id(), ticketNo, clock.instant());
        }
    }
}
