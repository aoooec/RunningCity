package com.runningcity.run.analysis.distance;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DistanceSnapshotReconciliationSchedulerTest {

    @Test
    void oneTickInvokesExactlyOneBoundedReconciliation() {
        DistanceSnapshotReconciler reconciler = mock(DistanceSnapshotReconciler.class);
        DistanceSnapshotReconciliationScheduler scheduler =
                new DistanceSnapshotReconciliationScheduler(reconciler);

        scheduler.reconcileOne();

        verify(reconciler).reconcileOne();
    }

    @Test
    void boundedInvariantFailureDoesNotEscapeScheduler() {
        DistanceSnapshotReconciler reconciler = mock(DistanceSnapshotReconciler.class);
        DistanceSnapshotReconciliationScheduler scheduler =
                new DistanceSnapshotReconciliationScheduler(reconciler);
        when(reconciler.reconcileOne()).thenThrow(
                new DistanceSnapshotMaterializationException(
                        DistanceSnapshotMaterializationException.ErrorCode
                                .CONFLICT_PAYLOAD_MISMATCH
                )
        );

        List<ILoggingEvent> events = capture(scheduler::reconcileOne);

        assertEquals(1, events.size());
        assertEquals(
                "event=distance_snapshot_reconciliation_failed "
                        + "errorCode=CONFLICT_PAYLOAD_MISMATCH",
                events.getFirst().getFormattedMessage()
        );
        assertNull(events.getFirst().getThrowableProxy());
    }

    @Test
    void transactionFailureDoesNotEscapeScheduler() {
        DistanceSnapshotReconciler reconciler = mock(DistanceSnapshotReconciler.class);
        DistanceSnapshotReconciliationScheduler scheduler =
                new DistanceSnapshotReconciliationScheduler(reconciler);
        when(reconciler.reconcileOne()).thenThrow(new IllegalStateException("database"));

        List<ILoggingEvent> events = capture(scheduler::reconcileOne);

        assertEquals(1, events.size());
        assertEquals(
                "event=distance_snapshot_reconciliation_failed "
                        + "errorCode=RECONCILIATION_TRANSACTION_FAILED",
                events.getFirst().getFormattedMessage()
        );
        assertNull(events.getFirst().getThrowableProxy());
    }

    private List<ILoggingEvent> capture(Runnable invocation) {
        Logger logger = (Logger) LoggerFactory.getLogger(
                DistanceSnapshotReconciliationScheduler.class
        );
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertDoesNotThrow(invocation::run);
            return List.copyOf(appender.list);
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
