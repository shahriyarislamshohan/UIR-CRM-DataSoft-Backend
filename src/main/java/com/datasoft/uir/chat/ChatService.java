package com.datasoft.uir.chat;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.chat.ChatController.ChatRow;
import com.datasoft.uir.chat.ChatController.MessagePage;
import com.datasoft.uir.chat.ChatController.MessageView;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.file.Attachment;
import com.datasoft.uir.file.AttachmentRepository;
import com.datasoft.uir.file.FileService;
import com.datasoft.uir.file.FileView;
import com.datasoft.uir.live.Live;
import com.datasoft.uir.notification.NotificationLevel;
import com.datasoft.uir.notification.NotificationType;
import com.datasoft.uir.notification.Notifier;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.access.TicketAccess;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketRepository;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Backups;
import com.datasoft.uir.user.Role;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The chats of a ticket (UC21). */
@Service
@Transactional
public class ChatService {

    private static final int PAGE = 50;
    private static final int SHOWN = 200;

    private final ChatAccess access;
    private final ChatMessageRepository messages;
    private final ChatMessageRevisionRepository revisions;
    private final ChatMentionRepository mentions;
    private final ChatReadStateRepository reads;
    private final TicketRepository tickets;
    private final AttachmentRepository attachments;
    private final FileService files;
    private final AppUserRepository users;
    private final Backups backups;
    private final Notifier notifier;
    private final Live live;
    private final SettingsService settings;
    private final EntityManager em;
    private final Clock clock;

    public ChatService(ChatAccess access, ChatMessageRepository messages, ChatMessageRevisionRepository revisions, ChatMentionRepository mentions,
            ChatReadStateRepository reads, TicketRepository tickets, AttachmentRepository attachments, FileService files, AppUserRepository users, Backups backups,
            Notifier notifier, Live live, SettingsService settings, EntityManager em, Clock clock) {
        this.access = access;
        this.messages = messages;
        this.revisions = revisions;
        this.mentions = mentions;
        this.reads = reads;
        this.tickets = tickets;
        this.attachments = attachments;
        this.files = files;
        this.users = users;
        this.backups = backups;
        this.notifier = notifier;
        this.live = live;
        this.settings = settings;
        this.em = em;
        this.clock = clock;
    }

    // ---- lists

    /** Chats with messages, the newest first. */
    @Transactional(readOnly = true)
    public PageResponse<ChatRow> chats(CurrentUser me, PageQuery paging) {
        Reader reader = access.reader(me);
        String where = access.whereMessage(reader).orElse(null);
        if (where == null) {
            return new PageResponse<>(List.of(), paging.page(), paging.size(), 0);
        }
        // First only the numbers: sorting whole messages would take too long. All of them at once, because counting the chats is as much work as finding them.
        TypedQuery<Long> query = em.createQuery("SELECT MAX(m.id) FROM ChatMessage m JOIN m.ticket t WHERE " + where + " GROUP BY t.id, m.channel ORDER BY MAX(m.id) DESC", Long.class);
        access.setValues(query, reader);
        List<Long> all = query.getResultList();
        List<Long> ids = all.stream().skip((long) paging.page() * paging.size()).limit(paging.size()).toList();
        List<ChatMessage> last = ids.isEmpty() ? List.of() : em.createQuery("SELECT m FROM ChatMessage m JOIN FETCH m.sender JOIN FETCH m.ticket WHERE m.id IN :ids ORDER BY m.id DESC", ChatMessage.class)
                .setParameter("ids", ids).getResultList();
        Map<String, Integer> unread = unread(reader, last.stream().map(message -> message.getTicket().getId()).toList());
        ChatAccess.Known known = access.known(last.stream().map(ChatMessage::getTicket).toList());
        return new PageResponse<>(last.stream().map(message -> row(message.getTicket(), message.getChannel(), message, reader, unread, known)).toList(), paging.page(), paging.size(),
                all.size());
    }

    /** Chats with at least one new message. */
    @Transactional(readOnly = true)
    public long unreadChats(Reader reader) {
        String where = access.whereMessage(reader).orElse(null);
        if (where == null) {
            return 0;
        }
        // MySQL counts. Otherwise thousands of rows come here only to be counted.
        TypedQuery<Long> query = em.createQuery("SELECT COUNT(*) FROM (SELECT DISTINCT t.id AS ticketId, m.channel AS channel FROM ChatMessage m JOIN m.ticket t LEFT JOIN ChatReadState r ON r.id.ticketId = t.id AND r.id.channel = m.channel "
                + "AND r.id.userId = :me WHERE m.sender.id <> :me AND m.id > COALESCE(r.lastReadMessageId, 0) AND " + where + ") x", Long.class).setParameter("me", reader.me().id());
        access.setValues(query, reader);
        return query.getSingleResult();
    }

    /** All chats of one ticket that this person is in, also without a message, when there is somebody to write to. */
    @Transactional(readOnly = true)
    public List<ChatRow> ofTicket(CurrentUser me, String ticketNo) {
        Reader reader = access.reader(me);
        Ticket ticket = access.ticket(reader, ticketNo);
        Map<String, Integer> unread = unread(reader, List.of(ticket.getId()));
        List<ChatRow> rows = new ArrayList<>();
        for (ChatChannel channel : ChatChannel.values()) {
            if (access.isIn(reader, ticket, channel)) {
                ChatMessage last = messages.newest(ticket.getId(), channel, 1).stream().findFirst().orElse(null);
                if (last != null || canWrite(ticket, channel, reader)) {
                    rows.add(row(ticket, channel, last, reader, unread, access.known(List.of(ticket))));
                }
            }
        }
        return rows;
    }

    private ChatRow row(Ticket ticket, ChatChannel channel, ChatMessage last, Reader reader, Map<String, Integer> unread, ChatAccess.Known known) {
        Others others = others(ticket, channel, reader, known);
        String text = last == null ? null : last.getBody().isEmpty() ? "Sent a file" : last.getBody().length() > SHOWN ? last.getBody().substring(0, SHOWN) : last.getBody();
        return new ChatRow(ticket.getTicketNo(), ticket.getTitle(), channel, others.name(), others.role(), text, last != null && last.getSender().getId() == reader.me().id(),
                last == null ? null : last.getCreatedAt(), unread.getOrDefault(ticket.getId() + ":" + channel, 0));
    }

    private Map<String, Integer> unread(Reader reader, List<Long> ticketIds) {
        Map<String, Integer> found = new HashMap<>();
        if (!ticketIds.isEmpty()) {
            em.createQuery("""
                    SELECT m.ticket.id, m.channel, COUNT(m) FROM ChatMessage m
                    LEFT JOIN ChatReadState r ON r.id.ticketId = m.ticket.id AND r.id.channel = m.channel AND r.id.userId = :me
                    WHERE m.ticket.id IN :ids AND m.sender.id <> :me AND m.id > COALESCE(r.lastReadMessageId, 0) GROUP BY m.ticket.id, m.channel""", Object[].class)
                    .setParameter("ids", ticketIds).setParameter("me", reader.me().id()).getResultList()
                    .forEach(line -> found.put(line[0] + ":" + line[1], ((Long) line[2]).intValue()));
        }
        return found;
    }

    /** Who is on the other side, with names that this person may read. */
    private record Others(String name, String role, List<String> names, boolean hidden) {
    }

    private Others others(Ticket ticket, ChatChannel channel, Reader reader, ChatAccess.Known known) {
        List<AppUser> people = access.people(ticket, channel, known).stream().filter(user -> !reader.is(user)).toList();
        List<String> names = people.stream().map(user -> ChatAccess.name(user, channel, reader)).distinct().toList();
        // Developers talk with the PM. The others are not interesting for them.
        List<AppUser> shown = reader.role() == Role.DEVELOPER ? people.stream().filter(user -> user.getRole() == Role.PROJECT_MANAGER).toList() : people;
        String name = shown.isEmpty() ? "Nobody now" : shown.stream().map(user -> ChatAccess.name(user, channel, reader)).distinct().collect(Collectors.joining(" and "));
        return new Others(name, shown.isEmpty() ? null : shown.getFirst().getRole().label(), names.stream().filter(one -> !one.equals(ChatAccess.HIDDEN)).toList(),
                names.contains(ChatAccess.HIDDEN));
    }

    private boolean canWrite(Ticket ticket, ChatChannel channel, Reader reader) {
        return ticket.getStatus() != TicketStatus.CLOSED && access.people(ticket, channel).stream().anyMatch(user -> !reader.is(user));
    }

    // ---- one chat

    @Transactional(readOnly = true)
    public MessagePage page(CurrentUser me, String ticketNo, ChatChannel channel, Long beforeId) {
        Reader reader = access.reader(me);
        Ticket ticket = access.find(reader, ticketNo, channel);
        List<ChatMessage> found = beforeId == null ? messages.newest(ticket.getId(), channel, PAGE + 1) : messages.olderThan(ticket.getId(), channel, beforeId, PAGE + 1);
        List<ChatMessage> shown = found.stream().limit(PAGE).toList().reversed();
        Map<Long, List<FileView>> attached = shown.isEmpty() ? Map.of() : attachments.ofMessages(shown.stream().map(ChatMessage::getId).toList()).stream()
                .collect(Collectors.groupingBy(file -> file.getMessage().getId(), Collectors.mapping(FileService::view, Collectors.toList())));
        Others others = others(ticket, channel, reader, access.known(List.of(ticket)));
        boolean closed = ticket.getStatus() == TicketStatus.CLOSED;
        List<Long> developers = numbered(ticket, channel, reader);
        return new MessagePage(shown.stream().map(message -> view(message, attached.getOrDefault(message.getId(), List.of()), reader, closed, developers)).toList(), found.size() > PAGE,
                canWrite(ticket, channel, reader), closed, others.name(), others.role(), others.names(), others.hidden());
    }

    /** Everyone who ever developed this ticket, in the order they came. Only developers need it: they see "Developer 2" and no name (4.4). */
    private List<Long> numbered(Ticket ticket, ChatChannel channel, Reader reader) {
        return channel == ChatChannel.PM_DEVELOPER && reader.role() == Role.DEVELOPER
                ? em.createQuery("SELECT a.developer.id FROM TicketAssignment a WHERE a.ticket.id = :id ORDER BY a.id", Long.class).setParameter("id", ticket.getId()).getResultStream().distinct().toList()
                : List.of();
    }

    /** For the answer to the own message. The writer needs no number for it. */
    private MessageView view(ChatMessage message, List<FileView> attached, Reader reader, boolean closed) {
        return view(message, attached, reader, closed, List.of());
    }

    private MessageView view(ChatMessage message, List<FileView> attached, Reader reader, boolean closed, List<Long> developers) {
        AppUser sender = message.getSender();
        boolean mine = sender.getId() == reader.me().id();
        String name = ChatAccess.name(sender, message.getChannel(), reader);
        int place = name.equals(ChatAccess.HIDDEN) ? developers.indexOf(sender.getId()) : -1;
        return new MessageView(message.getId(), name, sender.getRole().label(), place < 0 ? null : place + 1, mine, message.getBody(), attached, message.getCreatedAt(),
                message.getEditedAt(), mine && !closed && !clock.instant().isAfter(lastEdit(message)));
    }

    private Instant lastEdit(ChatMessage message) {
        return message.getCreatedAt().plus(Duration.ofMinutes(settings.number(Setting.CHAT_EDIT_MINUTES)));
    }

    public MessageView send(CurrentUser me, String ticketNo, ChatChannel channel, UUID clientMessageId, String text, List<Long> fileIds) {
        // Like every change of a ticket, so nobody closes it or takes the person out at the same moment. The same message twice waits here too.
        Ticket ticket = tickets.lockByNo(ticketNo).orElseThrow(TicketAccess::notFound);
        Reader reader = access.reader(me);
        if (!access.isIn(reader, ticket, channel)) {
            throw TicketAccess.notFound();
        }
        String body = text == null ? "" : text.strip();
        ChatMessage first = messages.bySender(me.id(), clientMessageId.toString()).orElse(null);
        if (first != null) {
            if (!first.getTicket().getId().equals(ticket.getId()) || first.getChannel() != channel) {
                throw broken("This message number belongs to another chat.");
            }
            if (first.getEditedAt() == null && !first.getBody().equals(body)) {
                throw broken("This message was sent already with another text. Please send the new text once more.");
            }
            return view(first, attachments.ofMessages(List.of(first.getId())).stream().map(FileService::view).toList(), reader, false);
        }
        if (ticket.getStatus() == TicketStatus.CLOSED) {
            throw new ApiException(ErrorCode.TICKET_CLOSED, "This ticket is closed. You can read the chat, but not write.");
        }
        List<AppUser> others = access.people(ticket, channel).stream().filter(user -> !reader.is(user)).toList();
        if (others.isEmpty()) {
            throw broken("There is nobody in this chat now.");
        }
        List<Attachment> sent = files.take(fileIds, me.id());
        if (body.isEmpty() && sent.isEmpty()) {
            throw broken("Please write a message or add a file.");
        }
        ChatMessage message = new ChatMessage();
        message.setTicket(ticket);
        message.setChannel(channel);
        message.setSender(users.findById(me.id()).orElseThrow());
        message.setClientMsgId(clientMessageId.toString());
        message.setBody(body);
        message.setCreatedAt(clock.instant());
        messages.saveAndFlush(message);
        files.attachToMessage(sent, message);
        tell(message, others, reader);
        read(ticket, channel, me.id(), message.getId());
        return view(message, sent.stream().map(FileService::view).toList(), reader, false);
    }

    /** The people of the chat, and the backups of those who are on leave today. Everyone is in the list only once. */
    private Map<Long, AppUser> withBackups(List<AppUser> people) {
        Map<Long, AppUser> all = new LinkedHashMap<>();
        people.forEach(person -> all.putIfAbsent(person.getId(), person));
        people.forEach(person -> users.backupOnLeave(person.getId(), backups.today()).ifPresent(backup -> all.putIfAbsent(backup.getId(), backup)));
        return all;
    }

    private void tell(ChatMessage message, List<AppUser> others, Reader reader) {
        Ticket ticket = message.getTicket();
        List<AppUser> mentioned = others.stream().filter(person -> mentions(message.getBody(), person, message.getChannel(), reader)).toList();
        for (AppUser person : mentioned) {
            ChatMention mention = new ChatMention();
            mention.setId(new ChatMention.Id(message.getId(), person.getId()));
            mentions.save(mention);
            // Without the text of the message: it must not get into an email (10.2, rule 6).
            String from = person.getRole() == Role.DEVELOPER && message.getSender().getRole() == Role.DEVELOPER ? "Someone" : message.getSender().getFullName();
            notifier.tell(person, reader.me().id(), NotificationType.NEEDS_ME, NotificationLevel.IMPORTANT, ticket, from + " asks you in the chat of " + ticket.getTicketNo(),
                    ticket.getTitle());
        }
        // Whoever got the important line does not need the other one too. That includes the backups of the mentioned people.
        Set<Long> known = withBackups(mentioned).keySet();
        withBackups(others).values().stream().filter(person -> !known.contains(person.getId()) && !reader.is(person))
                .forEach(person -> notifier.tellChat(person, ticket, message.getChannel().name()));
        live(ticket, message.getChannel());
    }

    private void live(Ticket ticket, ChatChannel channel) {
        live.chat(withBackups(access.people(ticket, channel)).keySet(), ticket.getTicketNo(), channel.name());
    }

    /** "@Rakib" or "@Rakib Hasan". Only people of this chat, and only names that the writer can see. */
    private static boolean mentions(String text, AppUser person, ChatChannel channel, Reader reader) {
        if (!ChatAccess.name(person, channel, reader).equals(person.getFullName())) {
            return false;
        }
        String full = Pattern.quote(person.getFullName());
        String first = Pattern.quote(person.getFullName().split(" ")[0]);
        return Pattern.compile("(?<![\\p{L}\\p{N}])@(?:" + full + "|" + first + ")(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text).find();
    }

    public MessageView edit(CurrentUser me, long id, String text) {
        // The ticket first, as in every change. Nobody can close it while the text is saved.
        String ticketNo = messages.findById(id).map(row -> row.getTicket().getTicketNo()).orElseThrow(ChatService::notFound);
        tickets.lockByNo(ticketNo).orElseThrow(ChatService::notFound);
        em.clear();
        ChatMessage message = messages.lockById(id).filter(row -> row.getSender().getId() == me.id()).orElseThrow(ChatService::notFound);
        Reader reader = access.reader(me);
        if (!access.isIn(reader, message.getTicket(), message.getChannel())) {
            throw notFound();
        }
        if (message.getTicket().getStatus() == TicketStatus.CLOSED) {
            throw new ApiException(ErrorCode.TICKET_CLOSED, "This ticket is closed. You can read the chat, but not write.");
        }
        if (clock.instant().isAfter(lastEdit(message))) {
            throw broken("A message can be edited for " + settings.number(Setting.CHAT_EDIT_MINUTES) + " minutes only.");
        }
        List<FileView> attached = attachments.ofMessages(List.of(id)).stream().map(FileService::view).toList();
        if (!message.getBody().equals(text.strip())) {
            revisions.save(new ChatMessageRevision(message, message.getBody(), clock.instant()));
            message.setBody(text.strip());
            message.setEditedAt(clock.instant());
            live(message.getTicket(), message.getChannel());
        }
        return view(message, attached, reader, false);
    }

    public void markRead(CurrentUser me, String ticketNo, ChatChannel channel, long messageId) {
        Ticket ticket = access.find(access.reader(me), ticketNo, channel);
        if (!messages.isIn(messageId, ticket.getId(), channel)) {
            throw notFound();
        }
        read(ticket, channel, me.id(), messageId);
        notifier.chatRead(me.id(), ticket.getId(), channel.name());
    }

    private void read(Ticket ticket, ChatChannel channel, long userId, long messageId) {
        reads.markRead(ticket.getId(), channel.name(), userId, messageId, clock.instant());
    }


    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "This message does not exist.");
    }

    private static ApiException broken(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }
}
