package com.runningcity.report.coaching.provider;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.input.RunCoachingInputV1;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoachingProviderRequestProjectorTest {
    private final CoachingProviderRequestProjector projector = new CoachingProviderRequestProjector();

    @Test
    void projectionIsDeterministicAndContainsOnlyTheApprovedProposalFacts() {
        CoachingProviderRequestV1 first = projector.project(input(true));
        CoachingProviderRequestV1 second = projector.project(input(true));
        String request = new String(first.utf8(), StandardCharsets.UTF_8);

        assertEquals(first.sha256(), second.sha256());
        assertEquals(request, new String(second.utf8(), StandardCharsets.UTF_8));
        assertTrue(request.contains("\"language\":\"ko-KR\""));
        assertTrue(request.contains("\"branch\":\"PROPOSAL\""));
        assertTrue(request.contains("\"metres\":5000"));
        assertTrue(request.contains("\"prior_anchor_metres\":4800"));
        assertTrue(request.contains("\"PRIOR_DISTANCE_ANCHOR\""));
        assertForbiddenAbsent(request);
    }

    @Test
    void reportOnlyProjectionOmitsUnavailableDistanceAndSubmittedOnlyValues() {
        String request = new String(projector.project(input(false)).utf8(), StandardCharsets.UTF_8);

        assertTrue(request.contains("\"branch\":\"REPORT_ONLY\""));
        assertTrue(request.contains("\"status\":\"MISSING\""));
        assertFalse(request.contains("\"metres\""));
        assertFalse(request.contains("perceived_effort"));
        assertTrue(request.contains("\"prior_anchor_metres\":null"));
        assertForbiddenAbsent(request);
    }

    private void assertForbiddenAbsent(String request) {
        for (String forbidden : new String[]{"owner", "user", "session", "source_set", "snapshot",
                "attempt", "timestamp", "sha", "hash", "gps", "route", "heart_rate", "cadence",
                "duration", "pace", "steps", "calories", "elevation", "note", "credential"}) {
            assertFalse(request.contains(forbidden), forbidden);
        }
    }

    private RunCoachingInputV1 input(boolean proposal) {
        DistanceEnvelopeResult envelope = proposal
                ? DistanceEnvelopeResult.envelope(DistanceEnvelopeResult.Direction.INCREASE_ALLOWED, 5000, 5500)
                : DistanceEnvelopeResult.reportOnly(DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING);
        return new RunCoachingInputV1(
                91L, 101L, 301L, Instant.ofEpochSecond(1_700_000_000L), (short) 1,
                "a".repeat(64), 201L, "RCV2-DISTANCE-SNAPSHOT-001",
                proposal ? RunCoachingInputV1.DistanceStatus.AVAILABLE : RunCoachingInputV1.DistanceStatus.MISSING,
                proposal ? "NONE" : "SOURCE_MISSING", proposal ? 5000L : null,
                "RCV2-COACHING-READINESS-001",
                proposal ? new RunCoachingInputV1.Reflection("SUBMITTED", Instant.ofEpochSecond(1_700_000_100L), 1,
                        Instant.ofEpochSecond(1_700_000_100L), 3, 2)
                        : new RunCoachingInputV1.Reflection("TIMED_OUT", Instant.ofEpochSecond(1_700_000_100L), null, null, null, null),
                proposal ? new RunCoachingInputV1.Anchor(RunCoachingInputV1.Anchor.State.SELECTED, 88L,
                        Instant.ofEpochSecond(1_699_000_000L), (short) 1, "b".repeat(64), 191L,
                        "RCV2-DISTANCE-SNAPSHOT-001", 4800L) : RunCoachingInputV1.Anchor.notApplicable(),
                envelope
        );
    }
}
