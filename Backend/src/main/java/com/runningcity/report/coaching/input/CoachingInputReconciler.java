package com.runningcity.report.coaching.input;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CoachingInputReconciler {
    private final CoachingInputRepository repository;
    private final CoachingInputFreezer freezer;

    @Transactional
    public ReconciliationOutcome reconcileOne() {
        Optional<Long> sourceSetId = repository.claimNextMissingSourceSet();
        if (sourceSetId.isEmpty()) {
            return ReconciliationOutcome.NO_CANDIDATE;
        }
        Optional<CoachingInputRepository.CurrentSource> source =
                repository.lockCurrentSource(sourceSetId.orElseThrow());
        if (source.isEmpty()) {
            return ReconciliationOutcome.NO_CANDIDATE;
        }
        return freezer.freezeLocked(source.orElseThrow()).isPresent()
                ? ReconciliationOutcome.INPUT_FROZEN
                : ReconciliationOutcome.INCOMPLETE_SOURCE;
    }

    public enum ReconciliationOutcome {
        INPUT_FROZEN,
        INCOMPLETE_SOURCE,
        NO_CANDIDATE
    }
}
