package com.runningcity.run.analysis.distance;

@FunctionalInterface
public interface DistanceSnapshotRequestPort {
    void afterFirstAppliedPhoneFinish(long sessionId);
}
