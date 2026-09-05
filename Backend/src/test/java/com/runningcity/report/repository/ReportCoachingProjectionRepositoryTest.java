package com.runningcity.report.repository;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ReportCoachingProjectionRepositoryTest {
    @Test
    void legacyDetailHasNoCoachingEvaluation() {
        assertNull(new ReportCoachingProjectionRepository.DetailProjection(
                false, null, null, null, null, null
        ).toPublicResponse());
    }

    @Test
    void selectedDetailProjectsOnlyFieldsAllowedForItsPublicState() {
        var notApplicable = new ReportCoachingProjectionRepository.DetailProjection(
                true, null, null, null, null, null
        ).toPublicResponse();
        assertEquals("NOT_APPLICABLE", notApplicable.state());
        assertNull(notApplicable.outcome());
        assertNull(notApplicable.reason());
        assertNull(notApplicable.targetMetres());
        assertNull(notApplicable.completionStatus());

        var pending = new ReportCoachingProjectionRepository.DetailProjection(
                true, 3L, null, null, null, null
        ).toPublicResponse();
        assertEquals("PENDING", pending.state());
        assertNull(pending.outcome());

        var completed = new ReportCoachingProjectionRepository.DetailProjection(
                true, 3L, "MET", "TARGET_REACHED", 5_000L, true
        ).toPublicResponse();
        assertEquals("EVALUATED", completed.state());
        assertEquals("MET", completed.outcome());
        assertEquals("TARGET_REACHED", completed.reason());
        assertEquals(5_000L, completed.targetMetres());
        assertEquals("COMPLETED_BY_THIS_RUN", completed.completionStatus());

        var alreadyCompleted = new ReportCoachingProjectionRepository.DetailProjection(
                true, 3L, "MET", "TARGET_REACHED", 5_000L, false
        ).toPublicResponse();
        assertEquals("ALREADY_COMPLETED", alreadyCompleted.completionStatus());

        var remains = new ReportCoachingProjectionRepository.DetailProjection(
                true, 3L, "UNVERIFIABLE", "DISTANCE_MISSING", 5_000L, false
        ).toPublicResponse();
        assertEquals("MISSION_REMAINS_ACTIVE", remains.completionStatus());
    }
}
