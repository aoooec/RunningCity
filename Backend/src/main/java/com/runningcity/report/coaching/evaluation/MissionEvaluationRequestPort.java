package com.runningcity.report.coaching.evaluation;

@FunctionalInterface
public interface MissionEvaluationRequestPort {
    void afterDistanceSnapshotReady(long sessionId);
}
