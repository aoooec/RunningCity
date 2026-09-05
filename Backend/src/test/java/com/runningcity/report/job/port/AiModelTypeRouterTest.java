package com.runningcity.report.job.port;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AiModelTypeRouterTest {
    @Test
    void routesOnlyMatchingInputKinds() {
        AtomicInteger legacyCalls = new AtomicInteger();
        AtomicInteger coachingCalls = new AtomicInteger();
        AiModelPort legacy = (request, timeout) -> {
            legacyCalls.incrementAndGet(); return new AiModelResult("legacy", "ok");
        };
        AiModelPort coaching = (request, timeout) -> {
            coachingCalls.incrementAndGet(); return new AiModelResult("coaching", "ok");
        };
        AiModelTypeRouter router = new AiModelTypeRouter(legacy, coaching);

        router.generate(request("V1_REPORT_COMPAT"), Duration.ofSeconds(1));
        router.generate(request("RUN_COACHING_V1"), Duration.ofSeconds(1));

        assertEquals(1, legacyCalls.get());
        assertEquals(1, coachingCalls.get());
    }

    private AiModelRequest request(String kind) {
        return new AiModelRequest(kind, 1, "a".repeat(64), "{}", 1);
    }
}
