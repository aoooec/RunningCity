package com.runningcity.report.coaching.readiness;

import com.runningcity.report.coaching.input.CoachingInputFreezeRequestPort;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CoachingReadinessAdaptersTest {

    @Test
    void sourceAdapterDelegatesAndContainsBoundedFailures() {
        CoachingReadinessActivator activator = mock(CoachingReadinessActivator.class);
        CoachingInputFreezeRequestPort inputPort = mock(CoachingInputFreezeRequestPort.class);
        CoachingReadinessAfterSourceAdapter adapter =
                new CoachingReadinessAfterSourceAdapter(activator, inputPort);

        adapter.afterSourceMayBeReady(11L);
        verify(activator).activateIfReady(11L);

        when(activator.activateIfReady(12L)).thenThrow(
                new CoachingReadinessActivationException(
                        CoachingReadinessActivationException.ErrorCode
                                .CONFLICT_PAYLOAD_MISMATCH
                )
        );
        List<ILoggingEvent> events = capture(
                CoachingReadinessAfterSourceAdapter.class,
                () -> adapter.afterSourceMayBeReady(12L)
        );
        assertEquals(
                "event=coaching_readiness_activation_failed "
                        + "errorCode=CONFLICT_PAYLOAD_MISMATCH",
                events.getFirst().getFormattedMessage()
        );
        assertNull(events.getFirst().getThrowableProxy());
    }

    @Test
    void schedulerInvokesBoundedReconciliationAndContainsInfrastructureFailure() {
        CoachingReadinessReconciler reconciler = mock(CoachingReadinessReconciler.class);
        CoachingReadinessReconciliationScheduler scheduler =
                new CoachingReadinessReconciliationScheduler(reconciler, 1);
        when(reconciler.reconcileOneStartingWith(
                CoachingReadinessReconciler.Preference.MISSING_REFLECTION_WAIT
        )).thenReturn(CoachingReadinessReconciler.ReconciliationOutcome.NO_CANDIDATE);

        scheduler.reconcileOne();
        verify(reconciler).reconcileOneStartingWith(
                CoachingReadinessReconciler.Preference.MISSING_REFLECTION_WAIT
        );

        when(reconciler.reconcileOneStartingWith(
                CoachingReadinessReconciler.Preference.MISSING_REFLECTION_WAIT
        )).thenThrow(new IllegalStateException("private detail"));
        List<ILoggingEvent> events = capture(
                CoachingReadinessReconciliationScheduler.class,
                scheduler::reconcileOne
        );
        assertEquals(
                "event=coaching_readiness_reconciliation_failed "
                        + "errorCode=RECONCILIATION_TRANSACTION_FAILED",
                events.getFirst().getFormattedMessage()
        );
        assertNull(events.getFirst().getThrowableProxy());
    }

    @Test
    void schedulerRotatesFairlyAcrossRecoveryKindsWithinOneBatch() {
        CoachingReadinessReconciler reconciler = mock(CoachingReadinessReconciler.class);
        CoachingReadinessReconciliationScheduler scheduler =
                new CoachingReadinessReconciliationScheduler(reconciler, 4);
        when(reconciler.reconcileOneStartingWith(
                CoachingReadinessReconciler.Preference.MISSING_REFLECTION_WAIT
        )).thenReturn(
                CoachingReadinessReconciler.ReconciliationOutcome.REFLECTION_WAIT_STARTED,
                CoachingReadinessReconciler.ReconciliationOutcome.NO_CANDIDATE
        );
        when(reconciler.reconcileOneStartingWith(
                CoachingReadinessReconciler.Preference.DUE_REFLECTION_TIMEOUT
        )).thenReturn(CoachingReadinessReconciler.ReconciliationOutcome.REFLECTION_TIMED_OUT);
        when(reconciler.reconcileOneStartingWith(
                CoachingReadinessReconciler.Preference.READY_SOURCE
        )).thenReturn(CoachingReadinessReconciler.ReconciliationOutcome.SOURCE_SET_ACTIVATED);

        scheduler.reconcileOne();

        var order = org.mockito.Mockito.inOrder(reconciler);
        order.verify(reconciler).reconcileOneStartingWith(
                CoachingReadinessReconciler.Preference.MISSING_REFLECTION_WAIT
        );
        order.verify(reconciler).reconcileOneStartingWith(
                CoachingReadinessReconciler.Preference.DUE_REFLECTION_TIMEOUT
        );
        order.verify(reconciler).reconcileOneStartingWith(
                CoachingReadinessReconciler.Preference.READY_SOURCE
        );
        order.verify(reconciler).reconcileOneStartingWith(
                CoachingReadinessReconciler.Preference.MISSING_REFLECTION_WAIT
        );
    }

    @Test
    void reconcilerStopsAfterOneDueTimeoutBeforeReadinessActivation() {
        CoachingReadinessRepository repository = mock(CoachingReadinessRepository.class);
        CoachingReadinessActivator activator = mock(CoachingReadinessActivator.class);
        CoachingReadinessReconciler reconciler =
                new CoachingReadinessReconciler(repository, activator);
        when(repository.startNextMissingReflectionWait()).thenReturn(Optional.empty());
        when(repository.transitionNextDueReflection()).thenReturn(Optional.of(17L));

        assertEquals(
                CoachingReadinessReconciler.ReconciliationOutcome.REFLECTION_TIMED_OUT,
                reconciler.reconcileOne()
        );

        verify(repository).startNextMissingReflectionWait();
        verify(repository).transitionNextDueReflection();
        verifyNoInteractions(activator);
    }

    @Test
    void preferredDueTimeoutIsNotStarvedByMissingWaitRows() {
        CoachingReadinessRepository repository = mock(CoachingReadinessRepository.class);
        CoachingReadinessActivator activator = mock(CoachingReadinessActivator.class);
        CoachingReadinessReconciler reconciler =
                new CoachingReadinessReconciler(repository, activator);
        when(repository.transitionNextDueReflection()).thenReturn(Optional.of(17L));

        assertEquals(
                CoachingReadinessReconciler.ReconciliationOutcome.REFLECTION_TIMED_OUT,
                reconciler.reconcileOneStartingWith(
                        CoachingReadinessReconciler.Preference.DUE_REFLECTION_TIMEOUT
                )
        );

        verify(repository).transitionNextDueReflection();
        verify(repository, never()).startNextMissingReflectionWait();
        verifyNoInteractions(activator);
    }

    private List<ILoggingEvent> capture(Class<?> type, Runnable invocation) {
        Logger logger = (Logger) LoggerFactory.getLogger(type);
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
