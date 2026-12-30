package com.datasoft.uir.file;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.chat.ChatAccess;
import com.datasoft.uir.chat.ChatMessage;
import com.datasoft.uir.common.Secrets;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.settings.Setting;
import com.datasoft.uir.common.settings.SettingsService;
import com.datasoft.uir.dispute.TicketDispute;
import com.datasoft.uir.ticket.access.Reader;
import com.datasoft.uir.ticket.access.TicketAccess;
import com.datasoft.uir.ticket.domain.InfoRequestKind;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketInfoRequest;
import com.datasoft.uir.ticket.domain.TicketReturn;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Files of tickets (11.2): upload first, then send the id with a form. */
@Service
@Transactional
public class FileService {

    private static final int MOST_WAITING = 50;
    private static final int NAME = 255;

    private final AttachmentRepository rows;
    private final FileStore store;
    private final FileScanner scanner;
    private final TicketAccess access;
    private final ChatAccess chats;
    private final AppUserRepository users;
    private final SettingsService settings;
    private final Clock clock;

    public FileService(AttachmentRepository rows, FileStore store, FileScanner scanner, TicketAccess access, ChatAccess chats, AppUserRepository users,
            SettingsService settings, Clock clock) {
        this.rows = rows;
        this.store = store;
        this.scanner = scanner;
        this.access = access;
        this.chats = chats;
        this.users = users;
        this.settings = settings;
        this.clock = clock;
    }

    public FileView upload(CurrentUser me, MultipartFile file) {
        int megabytes = settings.number(Setting.UPLOAD_MAX_MB);
        if (file.getSize() > megabytes * 1024L * 1024L) {
            throw new ApiException(ErrorCode.FILE_TOO_LARGE, "Please choose a file up to " + megabytes + " MB.");
        }
        String name = cleanName(file.getOriginalFilename());
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String type = FileTypes.check(name, bytes).orElseThrow(() -> new ApiException(ErrorCode.UNSUPPORTED_TYPE,
                "UIR takes PNG, JPG, PDF, TXT, LOG, CSV, DOCX, XLSX and ZIP. The content must fit to the name."));
        scanner.check(bytes);
        if (rows.countWaiting(me.id(), clock.instant().minus(Duration.ofDays(1))) >= MOST_WAITING) {
            throw broken("You added " + MOST_WAITING + " files in one day that you did not send. Please try again tomorrow.");
        }
        Attachment row = new Attachment();
        row.setStorageKey(store.save(bytes));
        row.setOriginalName(name);
        row.setContentType(type);
        row.setSizeBytes(bytes.length);
        row.setSha256(Secrets.sha256(bytes));
        row.setUploadedBy(users.findById(me.id()).orElseThrow());
        row.setUploadedAt(clock.instant());
        return view(rows.save(row));
    }

    /** Only for showing. A path and control characters have no place in a name. */
    private static String cleanName(String sent) {
        String name = sent == null ? "" : sent.replaceAll("\\p{Cntrl}", "").replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).strip();
        return name.length() <= NAME ? name : name.substring(name.length() - NAME);
    }

    // ---- attach

    /** Only own files, and each one only once. They stay locked until the ticket or the answer is saved. */
    public List<Attachment> take(List<Long> fileIds, long userId) {
        if (fileIds == null || fileIds.isEmpty()) {
            return List.of();
        }
        TreeSet<Long> wanted = new TreeSet<>(fileIds);
        List<Attachment> found = rows.lockWaiting(wanted, userId);
        if (found.size() != wanted.size()) {
            throw broken("One of the files is not there any more. Please add it again.");
        }
        return found;
    }

    public void attachToTicket(List<Attachment> files, Ticket ticket) {
        files.forEach(row -> {
            row.setOwnerType(AttachmentOwner.TICKET);
            row.setTicket(ticket);
        });
    }

    public void attachToQuestion(List<Attachment> files, TicketInfoRequest question) {
        files.forEach(row -> {
            row.setOwnerType(AttachmentOwner.INFO);
            row.setTicket(question.getTicket());
            row.setInfoRequest(question);
        });
    }

    public void attachToMessage(List<Attachment> files, ChatMessage message) {
        files.forEach(row -> {
            row.setOwnerType(AttachmentOwner.CHAT);
            row.setTicket(message.getTicket());
            row.setMessage(message);
        });
    }

    public void attachToReturn(List<Attachment> files, TicketReturn returned) {
        files.forEach(row -> {
            row.setOwnerType(AttachmentOwner.RETURN);
            row.setTicket(returned.getTicket());
            row.setTicketReturn(returned);
        });
    }

    public void attachToDispute(List<Attachment> files, TicketDispute dispute) {
        files.forEach(row -> {
            row.setOwnerType(AttachmentOwner.DISPUTE);
            row.setTicket(dispute.getTicket());
            row.setDispute(dispute);
        });
    }

    /** For a draft: the cleanup cannot delete these files until the draft is saved. */
    public void hold(Collection<Long> fileIds, long userId) {
        if (!fileIds.isEmpty()) {
            rows.lockWaiting(fileIds, userId);
        }
    }

    /** Files that are uploaded but not sent, for example of a draft. Others are left out. */
    @Transactional(readOnly = true)
    public List<FileView> waiting(Collection<Long> fileIds, long userId) {
        return fileIds.isEmpty() ? List.of() : rows.waiting(fileIds, userId).stream().map(FileService::view).toList();
    }

    // ---- read

    public static FileView view(Attachment row) {
        return new FileView(row.getId(), row.getOriginalName(), row.getContentType(), row.getSizeBytes(), row.getUploadedAt());
    }

    public record Download(String name, String contentType, byte[] bytes) {
    }

    /** The right is checked again for every download. Without it: 404. */
    @Transactional(readOnly = true)
    public Download download(CurrentUser me, long id) {
        Attachment row = rows.findById(id).filter(file -> mayRead(access.reader(me), file)).orElseThrow(FileService::notFound);
        return new Download(row.getOriginalName(), row.getContentType(), store.read(row.getStorageKey()));
    }

    private boolean mayRead(Reader reader, Attachment file) {
        if (file.getOwnerType() == null) {
            return file.getUploadedBy().getId() == reader.me().id();
        }
        if (!access.canSee(reader, file.getTicket())) {
            return false;
        }
        if (file.getOwnerType() == AttachmentOwner.CHAT) {
            // Only the people of the chat, also not the Overall Administrator (D8).
            return chats.isIn(reader, file.getTicket(), file.getMessage().getChannel());
        }
        return reader.isOverallAdmin() || mayRead(reader.role(), reader.ofClient(), file);
    }

    private static boolean mayRead(Role role, boolean ofClient, Attachment file) {
        boolean leadsClient = role == Role.CLIENT_SUPERVISOR || role == Role.CLIENT_ADMIN;
        return switch (file.getOwnerType()) {
            case TICKET -> true;
            case RETURN, DISPUTE -> leadsClient || role == Role.ISSUE_ANALYZER || role == Role.DATASOFT_ADMIN || role == Role.PROJECT_MANAGER;
            case INFO -> file.getInfoRequest().getKind() == InfoRequestKind.REPORTER ? ofClient : leadsClient || !ofClient;
            case CHAT -> false;
        };
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "This file does not exist.");
    }

    private static ApiException broken(String detail) {
        return new ApiException(ErrorCode.RULE_BROKEN, detail);
    }
}
