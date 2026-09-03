package com.runningcity.report.coaching.readiness;

import com.runningcity.report.coaching.input.CoachingInputFreezeRequestPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class CoachingReadinessAfterSourceAdapter implements CoachingReadinessRequestPort {
    private final CoachingReadinessActivator activator;
    private final CoachingInputFreezeRequestPort coachingInputFreezeRequestPort;

    @Override
    public void afterSourceMayBeReady(long sessionId) {
        try {
            activator.activateIfReady(sessionId).ifPresent(
                    sourceSet -> coachingInputFreezeRequestPort.afterSourceSetReady(
                            sourceSet.sourceSetId()
                    )
            );
        } catch (CoachingReadinessActivationException exception) {
            log.error(
                    "event=coaching_readiness_activation_failed errorCode={}",
                    exception.getErrorCode()
            );
        } catch (RuntimeException exception) {
            log.error(
                    "event=coaching_readiness_activation_failed "
                            + "errorCode=ACTIVATION_TRANSACTION_FAILED"
            );
        }
    }
}
