package com.runningcity.report.coaching.evaluation;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MissionEvaluationAfterSnapshotAdapter implements MissionEvaluationRequestPort {
    private final MissionEvaluationService service;

    @Override
    public void afterDistanceSnapshotReady(long sessionId) {
        service.evaluate(sessionId);
    }
}
