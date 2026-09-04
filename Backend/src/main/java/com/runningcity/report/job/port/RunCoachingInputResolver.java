package com.runningcity.report.job.port;

import com.runningcity.report.coaching.input.RunCoachingInputV1;

@FunctionalInterface
public interface RunCoachingInputResolver {
    RunCoachingInputV1 resolve(AiModelRequest request);
}
