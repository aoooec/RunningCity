package com.runningcity.report.coaching.input;

import com.runningcity.report.job.service.CoachingGenerationJobCreationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CoachingInputReconciler {
    private final CoachingInputRepository repository;
    private final CoachingGenerationJobCreationService generationJobs;

    @Transactional
    public ReconciliationOutcome reconcileOne() {
        Optional<Long> sourceSetId = repository.claimNextMissingSourceSet();
        if (sourceSetId.isEmpty()) {
            return ReconciliationOutcome.NO_CANDIDATE;
        }
        return switch (generationJobs.processSourceSet(sourceSetId.orElseThrow()).outcome()) {
            case JOB_READY -> ReconciliationOutcome.JOB_READY;
            case INPUT_FROZEN -> ReconciliationOutcome.INPUT_FROZEN;
            case INCOMPLETE_SOURCE -> ReconciliationOutcome.INCOMPLETE_SOURCE;
            case NO_CANDIDATE -> ReconciliationOutcome.NO_CANDIDATE;
        };
    }

    public enum ReconciliationOutcome {
        JOB_READY,
        INPUT_FROZEN,
        INCOMPLETE_SOURCE,
        NO_CANDIDATE
    }
}
