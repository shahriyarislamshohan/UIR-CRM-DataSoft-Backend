package com.datasoft.uir.live;

import com.datasoft.uir.live.Live.Event;
import com.datasoft.uir.live.Live.ForUsers;
import com.datasoft.uir.live.Live.Kind;
import com.datasoft.uir.live.Live.TicketChanged;
import com.datasoft.uir.ticket.access.TicketAccess;
import com.datasoft.uir.ticket.domain.TicketRepository;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.UserStatus;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/** Sends the live messages in the background, only to people who have UIR open. */
@Component
class LiveSender {

    private final SimpMessagingTemplate messages;
    private final SimpUserRegistry online;
    private final TicketRepository tickets;
    private final AppUserRepository users;
    private final TicketAccess access;
    private final TaskExecutor background;
    private final TransactionTemplate reading;

    LiveSender(SimpMessagingTemplate messages, SimpUserRegistry online, TicketRepository tickets, AppUserRepository users, TicketAccess access,
            @Qualifier("applicationTaskExecutor") TaskExecutor background, PlatformTransactionManager transactions) {
        this.messages = messages;
        this.online = online;
        this.tickets = tickets;
        this.users = users;
        this.access = access;
        this.background = background;
        this.reading = new TransactionTemplate(transactions);
        this.reading.setReadOnly(true);
    }

    private Set<Long> online() {
        return online.getUsers().stream().map(SimpUser::getName).map(Long::valueOf).collect(Collectors.toSet());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void send(ForUsers asked) {
        Set<Long> here = online();
        asked.userIds().stream().distinct().filter(here::contains).forEach(id -> send(id, asked.event()));
    }

    /** Also the number of a ticket is only for people who can see it now. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void send(TicketChanged changed) {
        Set<Long> here = online();
        if (here.isEmpty()) {
            return;
        }
        background.execute(() -> {
            List<Long> readers = reading.execute(status -> tickets.findByTicketNo(changed.ticketNo()).map(ticket -> users.findAllById(here).stream()
                    .filter(user -> user.getStatus() == UserStatus.ACTIVE && access.canSee(user, ticket)).map(user -> user.getId()).toList()).orElse(List.of()));
            readers.forEach(id -> send(id, new Event(Kind.TICKET_CHANGED, changed.ticketNo(), null)));
        });
    }

    private void send(long userId, Event event) {
        messages.convertAndSendToUser(Long.toString(userId), LiveConfig.EVENTS, event);
    }
}
