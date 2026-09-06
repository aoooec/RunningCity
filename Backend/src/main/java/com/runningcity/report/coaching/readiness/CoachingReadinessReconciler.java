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
        return reconcileOneStartingWith(Preference.MISSING_REFLECTION_WAIT);
    }

    @Transactional
    public ReconciliationOutcome reconcileOneStartingWith(Preference preferred) {
        Preference candidate = preferred;
        for (int index = 0; index < Preference.values().length; index++) {
            Optional<ReconciliationOutcome> outcome = reconcile(candidate);
            if (outcome.isPresent()) return outcome.orElseThrow();
            candidate = candidate.next();
        }
        return ReconciliationOutcome.NO_CANDIDATE;
    }

    private Optional<ReconciliationOutcome> reconcile(Preference preference) {
        return switch (preference) {
            case MISSING_REFLECTION_WAIT ->
                    repository.startNextMissingReflectionWait()
                            .map(ignored -> ReconciliationOutcome.REFLECTION_WAIT_STARTED);
            case DUE_REFLECTION_TIMEOUT ->
                    repository.transitionNextDueReflection()
                            .map(ignored -> ReconciliationOutcome.REFLECTION_TIMED_OUT);
            case READY_SOURCE -> {
                Optional<CoachingReadinessSource> source = repository.claimNextReadySource();
                if (source.isEmpty()) yield Optional.empty();
                activator.activateClaimed(source.orElseThrow());
                yield Optional.of(ReconciliationOutcome.SOURCE_SET_ACTIVATED);
            }
        };
    }

    public enum Preference {
        MISSING_REFLECTION_WAIT,
        DUE_REFLECTION_TIMEOUT,
        READY_SOURCE;

        public Preference next() {
            Preference[] values = values();
            return values[(ordinal() + 1) % values.length];
        }
    }

    public enum ReconciliationOutcome {
        REFLECTION_WAIT_STARTED,
        REFLECTION_TIMED_OUT,
        SOURCE_SET_ACTIVATED,
        NO_CANDIDATE
    }
}
