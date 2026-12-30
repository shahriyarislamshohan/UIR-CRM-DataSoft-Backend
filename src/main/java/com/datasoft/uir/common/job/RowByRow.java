package com.datasoft.uir.common.job;

import java.util.List;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** For background jobs (6.4): every row has its own transaction, so one bad row never stops the others. */
@Component
public class RowByRow {

    /** The most ids that a query should give at once. */
    public static final int MOST = 50;

    private static final Logger log = LoggerFactory.getLogger(RowByRow.class);

    private final TransactionTemplate transaction;

    public RowByRow(PlatformTransactionManager transactions) {
        this.transaction = new TransactionTemplate(transactions);
    }

    /**
     * @param nextIds gives the next ids after the given one, in order, without a lock. A row that fails is tried again in the next
     *                run, and does not keep the rows behind it from their turn
     * @param work    must lock the row and check again that there is something to do. Another run can be faster
     */
    public void run(String job, LongFunction<List<Long>> nextIds, LongConsumer work) {
        long after = 0;
        while (true) {
            long start = after;
            List<Long> ids = transaction.execute(status -> nextIds.apply(start));
            if (ids.isEmpty()) {
                return;
            }
            for (long id : ids) {
                try {
                    transaction.executeWithoutResult(status -> work.accept(id));
                } catch (RuntimeException e) {
                    log.error("{}: row {} failed", job, id, e);
                }
            }
            after = ids.getLast();
        }
    }
}
