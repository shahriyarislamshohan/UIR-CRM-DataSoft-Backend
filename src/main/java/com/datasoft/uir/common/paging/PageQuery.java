package com.datasoft.uir.common.paging;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/** page and size of every list. The first page is 0, the largest page has 100 rows. */
public record PageQuery(@Min(0) Integer page, @Min(1) @Max(PageQuery.LARGEST) Integer size) {

    public static final int LARGEST = 100;
    private static final int NORMAL = 20;

    public PageQuery {
        page = page == null ? 0 : page;
        size = size == null ? NORMAL : size;
    }

    public PageRequest toPageable(Sort sort) {
        return PageRequest.of(page, size, sort);
    }
}
