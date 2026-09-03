package com.runningcity.report.coaching.input;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeCalculator;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeInput;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
