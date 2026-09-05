package com.runningcity.report.coaching.input;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeCalculator;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeInput;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.job.port.AiModelRequest;
import com.runningcity.report.job.port.CanonicalRunCoachingInputResolver;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunCoachingInputCanonicalizerTest {
    private static final Path FIXTURE = Path.of(
            "..", "docs", "v2", "fixtures", "coaching-input-001.json"
    );

    @Test
    void versionedFixturePinsExactUtf8TextAndHash() throws Exception {
        JsonNode fixture = new ObjectMapper().readTree(FIXTURE.toFile());
        JsonNode selected = fixture.path("cases").get(0);
        var canonical = RunCoachingInputCanonicalizer.canonicalize(selectedInput());

        assertEquals(selected.path("canonical_text").asText(), canonical.text());
        assertEquals(selected.path("sha256").asText(), canonical.sha256());
        assertEquals(canonical.sha256(), hex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.text().getBytes(StandardCharsets.UTF_8))));
        assertFalse(canonical.text().contains("input_frozen_at"));
        assertFalse(canonical.text().contains("note"));
    }

    @Test
    void timestampMustBeExactlyMicrosecondAligned() {
        RunCoachingInputV1 valid = selectedInput();
        RunCoachingInputV1 invalid = new RunCoachingInputV1(
                valid.ownerUserId(), valid.sourceSessionId(), valid.sourceSetId(),
                valid.runStartedAt().plusNanos(1), valid.sourceFinishSchemaVersion(),
                valid.sourceFinishSha256(), valid.distanceSnapshotId(),
                valid.distanceSnapshotContractVersion(), valid.distanceStatus(),
                valid.distanceReason(), valid.distanceMetres(), valid.readinessContractVersion(),
                valid.reflection(), valid.anchor(), valid.envelope()
        );
        assertThrows(IllegalArgumentException.class,
                () -> RunCoachingInputCanonicalizer.canonicalize(invalid));
    }

    @Test
    void schemaTwoFreezesExactPriorEvaluation() throws Exception {
        RunCoachingInputV1 legacy = selectedInput();
        RunCoachingInputV1 input = new RunCoachingInputV1(
                RunCoachingInputV1.SCHEMA_VERSION,
                legacy.ownerUserId(), legacy.sourceSessionId(), legacy.sourceSetId(),
                legacy.runStartedAt(), legacy.sourceFinishSchemaVersion(),
                legacy.sourceFinishSha256(), legacy.distanceSnapshotId(),
                legacy.distanceSnapshotContractVersion(), legacy.distanceStatus(),
                legacy.distanceReason(), legacy.distanceMetres(),
                legacy.readinessContractVersion(), legacy.reflection(), legacy.anchor(),
                legacy.envelope(), evaluated()
        );

        var canonical = RunCoachingInputCanonicalizer.canonicalize(input);
        JsonNode json = new ObjectMapper().readTree(canonical.text());
        assertEquals(2, json.path("schema_version").asInt());
        assertEquals("MET", json.path("prior_evaluation").path("outcome").asText());
        assertEquals(5_000L, json.path("prior_evaluation").path("target_metres").asLong());
        assertTrue(json.path("prior_evaluation").path("completion_applied").asBoolean());
        assertEquals(canonical.sha256(), hex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.text().getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void resolverReplaysSchemaOneAndRoundTripsSchemaTwo() {
        CanonicalRunCoachingInputResolver resolver =
                new CanonicalRunCoachingInputResolver();
        RunCoachingInputV1 legacy = selectedInput();
        assertResolverRoundTrip(resolver, legacy);
        assertResolverRoundTrip(resolver, new RunCoachingInputV1(
                RunCoachingInputV1.SCHEMA_VERSION,
                legacy.ownerUserId(), legacy.sourceSessionId(), legacy.sourceSetId(),
                legacy.runStartedAt(), legacy.sourceFinishSchemaVersion(),
                legacy.sourceFinishSha256(), legacy.distanceSnapshotId(),
                legacy.distanceSnapshotContractVersion(), legacy.distanceStatus(),
                legacy.distanceReason(), legacy.distanceMetres(),
                legacy.readinessContractVersion(), legacy.reflection(), legacy.anchor(),
                legacy.envelope(), evaluated()
        ));
    }

    private void assertResolverRoundTrip(
            CanonicalRunCoachingInputResolver resolver,
            RunCoachingInputV1 input
    ) {
        var canonical = RunCoachingInputCanonicalizer.canonicalize(input);
        RunCoachingInputV1 resolved = resolver.resolve(new AiModelRequest(
                RunCoachingInputV1.INPUT_KIND, input.schemaVersion(),
                canonical.sha256(), canonical.text(), 1
        ));
        var replay = RunCoachingInputCanonicalizer.canonicalize(resolved);
        assertEquals(input.schemaVersion(), resolved.schemaVersion());
        assertEquals(input.priorEvaluation(), resolved.priorEvaluation());
        assertEquals(canonical.text(), replay.text());
        assertEquals(canonical.sha256(), replay.sha256());
    }

    private RunCoachingInputV1.PriorEvaluation evaluated() {
        return new RunCoachingInputV1.PriorEvaluation(
                RunCoachingInputV1.PriorEvaluation.State.EVALUATED,
                401L, 501L, "RCV2-MISSION-EVALUATOR-001",
                "RCV2-COACHING-CRITERIA-001", "c".repeat(64),
                "DISTANCE", "GTE", "METRES", 5_000L,
                "MET", "TARGET_REACHED", true
        );
    }

    private RunCoachingInputV1 selectedInput() {
        Instant start = Instant.ofEpochSecond(1_700_000_000L);
        Instant terminal = Instant.ofEpochSecond(1_700_003_600L);
        DistanceEnvelopeResult envelope = new DistanceEnvelopeCalculator().calculate(
                new DistanceEnvelopeInput(
                        DistanceEnvelopeInput.DistanceOutcome.AVAILABLE, 5_000L,
                        DistanceEnvelopeInput.ReflectionTerminal.SUBMITTED,
                        DistanceEnvelopeInput.PerceivedEffort.VERY_EASY,
                        DistanceEnvelopeInput.Satisfaction.SATISFIED, 4_800L
                )
        );
        return new RunCoachingInputV1(
                11L, 101L, 301L, start, (short) 1,
                "a".repeat(64), 201L, "RCV2-DISTANCE-SNAPSHOT-001",
                RunCoachingInputV1.DistanceStatus.AVAILABLE, "NONE", 5_000L,
                "RCV2-COACHING-READINESS-001",
                new RunCoachingInputV1.Reflection("SUBMITTED", terminal, 1, terminal, 1, 3),
                new RunCoachingInputV1.Anchor(
                        RunCoachingInputV1.Anchor.State.SELECTED, 91L,
                        Instant.ofEpochSecond(1_699_913_600L), (short) 1, "b".repeat(64),
                        191L, "RCV2-DISTANCE-SNAPSHOT-001", 4_800L
                ),
                envelope
        );
    }

    private String hex(byte[] bytes) {
        return java.util.HexFormat.of().formatHex(bytes);
    }
}
