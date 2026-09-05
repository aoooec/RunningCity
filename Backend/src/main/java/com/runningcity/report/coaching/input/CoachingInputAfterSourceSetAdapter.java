package com.runningcity.report.coaching.input;

import com.runningcity.report.job.service.CoachingGenerationJobCreationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class CoachingInputAfterSourceSetAdapter implements CoachingInputFreezeRequestPort {
    private final CoachingGenerationJobCreationService generationJobs;

    @Override
    public void afterSourceSetReady(long sourceSetId) {
        try {
            generationJobs.processSourceSet(sourceSetId);
        } catch (CoachingInputFreezeException exception) {
            log.error("event=coaching_input_freeze_failed errorCode=INVARIANT_FAILURE");
        } catch (RuntimeException exception) {
            log.error("event=coaching_input_freeze_failed errorCode=FREEZE_TRANSACTION_FAILED");
        }
    }
}
