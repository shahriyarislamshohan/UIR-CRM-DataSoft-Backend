package com.datasoft.uir.ticket.api;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.paging.PageQuery;
import com.datasoft.uir.common.paging.PageResponse;
import com.datasoft.uir.file.FileService;
import com.datasoft.uir.ticket.api.TicketController.DraftRequest;
import com.datasoft.uir.ticket.api.TicketController.DraftView;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.TicketDraft;
import com.datasoft.uir.ticket.domain.TicketDraftRepository;
import com.datasoft.uir.user.AppUserRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Forms that are not finished (UC7). Only their owner sees them. */
@Service
@Transactional
class Drafts {

    private static final int MOST = 50;

    private final TicketDraftRepository rows;
    private final AppUserRepository users;
    private final FileService files;

    Drafts(TicketDraftRepository rows, AppUserRepository users, FileService files) {
        this.rows = rows;
        this.users = users;
        this.files = files;
    }

    @Transactional(readOnly = true)
    PageResponse<DraftView> list(CurrentUser me, PageQuery paging) {
        return PageResponse.of(rows.findByOwnerId(me.id(), paging.toPageable(Sort.by(Sort.Direction.DESC, "updatedAt", "id"))), row -> view(row, me));
    }

    @Transactional(readOnly = true)
    DraftView get(CurrentUser me, long id) {
        return view(mine(me, id), me);
    }

    DraftView add(CurrentUser me, DraftRequest request) {
        if (rows.countByOwnerId(me.id()) >= MOST) {
            throw new ApiException(ErrorCode.RULE_BROKEN, "You have " + MOST + " drafts already. Please delete one first.");
        }
        TicketDraft row = new TicketDraft();
        row.setOwner(users.findById(me.id()).orElseThrow());
        hold(request, me);
        row.setFormData(data(request));
        return view(rows.saveAndFlush(row), me);
    }

    DraftView change(CurrentUser me, long id, DraftRequest request) {
        TicketDraft row = mine(me, id);
        hold(request, me);
        row.setFormData(data(request));
        return view(rows.saveAndFlush(row), me);
    }

    private void hold(DraftRequest request, CurrentUser me) {
        files.hold(request.fileIds() == null ? List.of() : request.fileIds(), me.id());
    }

    void delete(CurrentUser me, long id) {
        rows.delete(mine(me, id));
    }

    private TicketDraft mine(CurrentUser me, long id) {
        return rows.findById(id).filter(row -> row.getOwner().getId() == me.id())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "This draft does not exist."));
    }

    private static Map<String, Object> data(DraftRequest request) {
        Map<String, Object> data = new HashMap<>();
        data.put("productId", request.productId());
        data.put("title", request.title());
        data.put("description", request.description());
        data.put("urgency", request.urgency() == null ? null : request.urgency().name());
        data.put("issueStartedAt", request.issueStartedAt() == null ? null : request.issueStartedAt().toString());
        data.put("fileIds", request.fileIds() == null ? List.of() : request.fileIds());
        data.put("linkedTicketNo", request.linkedTicketNo());
        return data;
    }

    private DraftView view(TicketDraft row, CurrentUser me) {
        Map<String, Object> data = row.getFormData();
        List<Long> fileIds = ((List<?>) data.getOrDefault("fileIds", List.of())).stream().map(id -> ((Number) id).longValue()).toList();
        return new DraftView(row.getId(), data.get("productId") == null ? null : ((Number) data.get("productId")).longValue(), (String) data.get("title"),
                (String) data.get("description"), data.get("urgency") == null ? null : Priority.valueOf((String) data.get("urgency")),
                data.get("issueStartedAt") == null ? null : Instant.parse((String) data.get("issueStartedAt")), files.waiting(fileIds, me.id()),
                (String) data.get("linkedTicketNo"), row.getUpdatedAt());
    }
}
