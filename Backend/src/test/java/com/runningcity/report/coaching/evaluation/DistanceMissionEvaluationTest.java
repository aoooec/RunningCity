package com.runningcity.report.coaching.evaluation;

import com.runningcity.run.analysis.distance.DistanceFact;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DistanceMissionEvaluationTest {
    @Test
    void gteBoundaryIsExact() {
        assertResult(4_999, 5_000, "NOT_MET", "BELOW_TARGET");
        assertResult(5_000, 5_000, "MET", "TARGET_REACHED");
        assertResult(5_001, 5_000, "MET", "TARGET_REACHED");
        assertResult(0, 5_000, "NOT_MET", "BELOW_TARGET");
    }

    @Test
    void missingAndInvalidAreUnverifiable() {
        DistanceMissionEvaluation missing = DistanceMissionEvaluation.evaluate(
                DistanceFact.missing(), 5_000
        );
        assertEquals(DistanceMissionEvaluation.Outcome.UNVERIFIABLE, missing.outcome());
        assertEquals(DistanceMissionEvaluation.Reason.DISTANCE_MISSING, missing.reason());

        DistanceMissionEvaluation invalid = DistanceMissionEvaluation.evaluate(
                DistanceFact.invalid(DistanceFact.Reason.NEGATIVE), 5_000
        );
        assertEquals(DistanceMissionEvaluation.Outcome.UNVERIFIABLE, invalid.outcome());
        assertEquals(DistanceMissionEvaluation.Reason.DISTANCE_INVALID, invalid.reason());
    }

    private void assertResult(long metres, long target, String outcome, String reason) {
        DistanceMissionEvaluation result = DistanceMissionEvaluation.evaluate(
                DistanceFact.available(metres), target
        );
        assertEquals(outcome, result.outcome().name());
        assertEquals(reason, result.reason().name());
    }
}
