package com.runningcity.report.coaching.readiness;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CoachingReadinessReconciler {
    private final CoachingReadinessRepository repository;
    private final CoachingReadinessActivator activator;

    @Transactional
    public ReconciliationOutcome reconcileOne() {
        if (repository.startNextMissingReflectionWait().isPresent()) {
            return ReconciliationOutcome.REFLECTION_WAIT_STARTED;
        }
        if (repository.transitionNextDueReflection().isPresent()) {
            return ReconciliationOutcome.REFLECTION_TIMED_OUT;
        }
        Optional<CoachingReadinessSource> source = repository.claimNextReadySource();
        if (source.isEmpty()) {
            return ReconciliationOutcome.NO_CANDIDATE;
        }
        activator.activateClaimed(source.orElseThrow());
        return ReconciliationOutcome.SOURCE_SET_ACTIVATED;
    }

    public enum ReconciliationOutcome {
        REFLECTION_WAIT_STARTED,
        REFLECTION_TIMED_OUT,
        SOURCE_SET_ACTIVATED,
        NO_CANDIDATE
    }
}
