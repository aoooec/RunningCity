package com.runningcity.report.coaching.input;

@FunctionalInterface
public interface CoachingInputFreezeRequestPort {
    void afterSourceSetReady(long sourceSetId);
}
