package com.datasoft.uir.notification;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Sends a new message right after it is saved, so nobody waits 10 seconds for a login code. */
@Component
@ConditionalOnProperty("uir.jobs-enabled")
class OutboxWaker {

    record NewMessage() {
    }

    private final OutboxJob job;
    private final TaskExecutor background;

    OutboxWaker(OutboxJob job, @Qualifier("applicationTaskExecutor") TaskExecutor background) {
        this.job = job;
        this.background = background;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void wake(NewMessage event) {
        background.execute(job::run);
    }
}
