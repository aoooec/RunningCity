package com.runningcity.run.port;

@FunctionalInterface
public interface RunCompletionJobPort {
    void onFinishedPhoneRun(long sessionId);
}
