package com.runningcity.report.coaching.readiness;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class CoachingReadinessAfterSourceAdapter implements CoachingReadinessRequestPort {
    private final CoachingReadinessActivator activator;

    @Override
    public void afterSourceMayBeReady(long sessionId) {
        try {
            activator.activateIfReady(sessionId);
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
