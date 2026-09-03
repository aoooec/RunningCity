package com.runningcity.report.coaching.input;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class CoachingInputAfterSourceSetAdapter implements CoachingInputFreezeRequestPort {
    private final CoachingInputFreezer freezer;

    @Override
    public void afterSourceSetReady(long sourceSetId) {
        try {
            freezer.freezeIfReady(sourceSetId);
        } catch (CoachingInputFreezeException exception) {
            log.error("event=coaching_input_freeze_failed errorCode=INVARIANT_FAILURE");
        } catch (RuntimeException exception) {
            log.error("event=coaching_input_freeze_failed errorCode=FREEZE_TRANSACTION_FAILED");
        }
    }
}
