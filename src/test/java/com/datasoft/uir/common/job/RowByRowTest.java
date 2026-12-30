package com.datasoft.uir.common.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.datasoft.uir.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class RowByRowTest extends IntegrationTest {

    @Autowired
    RowByRow rows;

    @Test
    void aBadRowStopsNeitherTheNextRowNorTheNextPage() {
        List<Long> done = new ArrayList<>();
        rows.run("Test", after -> LongStream.rangeClosed(after + 1, 120).limit(RowByRow.MOST).boxed().toList(), id -> {
            if (id == 3 || id == 50) {
                throw new IllegalStateException("bad row");
            }
            done.add(id);
        });
        assertThat(done).hasSize(118).doesNotContain(3L, 50L).endsWith(120L);
    }
}
