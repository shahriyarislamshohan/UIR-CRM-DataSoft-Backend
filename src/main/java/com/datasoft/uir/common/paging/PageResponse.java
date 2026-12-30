package com.datasoft.uir.common.paging;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

public record PageResponse<T>(List<T> items, int page, int size, long total) {

    public static <E, T> PageResponse<T> of(Page<E> rows, Function<E, T> toView) {
        return new PageResponse<>(rows.map(toView).getContent(), rows.getNumber(), rows.getSize(), rows.getTotalElements());
    }
}
