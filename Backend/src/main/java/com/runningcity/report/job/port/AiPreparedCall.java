package com.runningcity.report.job.port;

import java.time.Duration;
import java.util.Optional;

/** Ephemeral, single-use provider call prepared from an immutable job input. */
public interface AiPreparedCall {
    Optional<AiProviderRequestAudit> audit();
    AiModelResult execute(Duration timeout);
}
