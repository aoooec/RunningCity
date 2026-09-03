package com.runningcity.report.coaching.readiness;

@FunctionalInterface
public interface CoachingReadinessRequestPort {
    void afterSourceMayBeReady(long sessionId);
}
