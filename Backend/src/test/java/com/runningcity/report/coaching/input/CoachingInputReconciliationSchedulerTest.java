package com.runningcity.report.coaching.input;

import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CoachingInputReconciliationSchedulerTest {

    @Test
    void drainsSeveralRecoverableInputsWithinOneBoundedRun() {
        CoachingInputReconciler reconciler = mock(CoachingInputReconciler.class);
        when(reconciler.reconcileOne()).thenReturn(
                CoachingInputReconciler.ReconciliationOutcome.JOB_READY,
                CoachingInputReconciler.ReconciliationOutcome.INPUT_FROZEN,
                CoachingInputReconciler.ReconciliationOutcome.NO_CANDIDATE
        );
        CoachingInputReconciliationScheduler scheduler =
                new CoachingInputReconciliationScheduler(reconciler, 8);

        scheduler.reconcileOne();

        verify(reconciler, times(3)).reconcileOne();
    }

    @Test
    void incompleteHeadStopsBatchToAvoidHotLoopingSameSource() {
        CoachingInputReconciler reconciler = mock(CoachingInputReconciler.class);
        when(reconciler.reconcileOne()).thenReturn(
                CoachingInputReconciler.ReconciliationOutcome.INCOMPLETE_SOURCE
        );
        CoachingInputReconciliationScheduler scheduler =
                new CoachingInputReconciliationScheduler(reconciler, 8);

        scheduler.reconcileOne();

        verify(reconciler).reconcileOne();
    }
}
