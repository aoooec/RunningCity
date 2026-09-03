package com.runningcity.run.reflection.port;

@FunctionalInterface
public interface ReflectionWaitStartPort {
    void afterFirstAppliedPhoneFinish(long sessionId);
}
