package com.runningcity.run.fingerprint;

import com.runningcity.global.exception.BaseException;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.exception.RunResponseCode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FinishPayloadV1CanonicalizerTest {
    @Test
    void v1GoldenPayloadAndHashStayStable() {
        var canonical = FinishPayloadV1Canonicalizer.canonicalize(baseRequest());
        String expected = """
                {"schema_version":1,"start_time_epoch_ms":1700000000000,"end_time_epoch_ms":1700000060000,"summary":{"total_steps":null,"total_distance_m":null,"total_calories":null,"avg_heart_rate_bpm":null,"duration_s":null,"avg_cadence_spm":null,"avg_pace_s_per_km":null,"elevation_m":null},"gps_points":[{"seq":1,"latitude":37,"longitude":127,"altitude":0,"speed":null,"created_at_epoch_ms":1700000000000}],"cadence_records":[],"heart_rate_records":[]}
                """.strip();

        assertEquals(expected, canonical.json());
        assertEquals(
                "583ce9588088c4b4558836e8f8b0abc7b60586f4848f45d8f87f568c89481fcd",
                canonical.sha256()
        );
    }

    @Test
    void normalizesExcludedTransportNullCollectionsAltitudeAndDecimalText() {
        FinishRequest left = baseRequest();
        left.setClientSecretKey("transport-a");
        left.setRewards(null);
        left.setCadenceRecords(null);
        left.setHeartRateRecords(null);
        left.getSummary().setTotalDistance(1_000.0);
        left.getSummary().setElevation(-0.0);
        left.getGpsPoints().getFirst().setAltitude(null);

        FinishRequest right = baseRequest();
        right.setClientSecretKey("transport-b");
        right.setRewards(FinishRequest.Rewards.builder().exp(999L).credit(777L).build());
        right.setCadenceRecords(List.of());
        right.setHeartRateRecords(List.of());
        right.getSummary().setTotalDistance(1e3);
        right.getSummary().setElevation(0.0);
        right.getGpsPoints().getFirst().setAltitude(-0.0);

        var first = FinishPayloadV1Canonicalizer.canonicalize(left);
        var second = FinishPayloadV1Canonicalizer.canonicalize(right);

        assertEquals((short) 1, first.schemaVersion());
        assertEquals(first.json(), second.json());
        assertEquals(first.sha256(), second.sha256());
        assertTrue(first.json().contains("\"total_distance_m\":1000"));
        assertTrue(first.json().contains("\"elevation_m\":0"));
        assertTrue(first.json().contains("\"altitude\":0"));
        assertTrue(first.json().contains("\"cadence_records\":[]"));
        assertTrue(first.json().contains("\"heart_rate_records\":[]"));
        assertTrue(!first.json().contains("transport") && !first.json().contains("reward"));
        assertTrue(first.sha256().matches("[0-9a-f]{64}"));
    }

    @Test
    void sortsCadenceAndHeartRateRecordsBySequence() {
        FinishRequest left = baseRequest();
        left.setCadenceRecords(List.of(cadence(2, 172.0), cadence(1, 171.0)));
        left.setHeartRateRecords(List.of(heartRate(2, 142), heartRate(1, 140)));

        FinishRequest right = baseRequest();
        right.setCadenceRecords(List.of(cadence(1, 171.0), cadence(2, 172.0)));
        right.setHeartRateRecords(List.of(heartRate(1, 140), heartRate(2, 142)));

        assertEquals(
                FinishPayloadV1Canonicalizer.canonicalize(left).sha256(),
                FinishPayloadV1Canonicalizer.canonicalize(right).sha256()
        );
    }

    @Test
    void preservesSpeedNullVersusZero() {
        FinishRequest nullSpeed = baseRequest();
        nullSpeed.getGpsPoints().getFirst().setSpeed(null);
        FinishRequest zeroSpeed = baseRequest();
        zeroSpeed.getGpsPoints().getFirst().setSpeed(0.0);

        assertNotEquals(
                FinishPayloadV1Canonicalizer.canonicalize(nullSpeed).sha256(),
                FinishPayloadV1Canonicalizer.canonicalize(zeroSpeed).sha256()
        );
    }

    @Test
    void emitsEveryNullableSummaryKey() {
        String json = FinishPayloadV1Canonicalizer.canonicalize(baseRequest()).json();

        assertTrue(json.contains("\"summary\":{"));
        assertTrue(json.contains("\"total_steps\":null"));
        assertTrue(json.contains("\"total_distance_m\":null"));
        assertTrue(json.contains("\"total_calories\":null"));
        assertTrue(json.contains("\"avg_heart_rate_bpm\":null"));
        assertTrue(json.contains("\"duration_s\":null"));
        assertTrue(json.contains("\"avg_cadence_spm\":null"));
        assertTrue(json.contains("\"avg_pace_s_per_km\":null"));
        assertTrue(json.contains("\"elevation_m\":null"));
    }

    @Test
    void rejectsDuplicateCadenceOrHeartRateSequenceWithStableCode() {
        FinishRequest duplicateCadence = baseRequest();
        duplicateCadence.setCadenceRecords(List.of(cadence(1, 170.0), cadence(1, 171.0)));

        BaseException cadenceFailure = assertThrows(
                BaseException.class,
                () -> FinishPayloadV1Canonicalizer.canonicalize(duplicateCadence)
        );
        assertEquals(RunResponseCode.RECORD_SEQ_DUPLICATE, cadenceFailure.getResponseCode());

        FinishRequest duplicateHeartRate = baseRequest();
        duplicateHeartRate.setHeartRateRecords(List.of(heartRate(1, 140), heartRate(1, 141)));

        BaseException heartRateFailure = assertThrows(
                BaseException.class,
                () -> FinishPayloadV1Canonicalizer.canonicalize(duplicateHeartRate)
        );
        assertEquals(RunResponseCode.RECORD_SEQ_DUPLICATE, heartRateFailure.getResponseCode());
    }

    @Test
    void rejectsNonFiniteKnownDecimal() {
        FinishRequest request = baseRequest();
        request.getSummary().setTotalDistance(Double.POSITIVE_INFINITY);

        BaseException failure = assertThrows(
                BaseException.class,
                () -> FinishPayloadV1Canonicalizer.canonicalize(request)
        );

        assertEquals(RunResponseCode.JSON_SERIALIZATION_FAILED, failure.getResponseCode());
    }

    private FinishRequest baseRequest() {
        return FinishRequest.builder()
                .startTime(1_700_000_000_000L)
                .endTime(1_700_000_060_000L)
                .summary(FinishRequest.Summary.builder().build())
                .gpsPoints(new java.util.ArrayList<>(List.of(
                        FinishRequest.GpsPoint.builder()
                                .seq(1)
                                .latitude(37.0)
                                .longitude(127.0)
                                .createdAt(1_700_000_000_000L)
                                .build()
                )))
                .cadenceRecords(List.of())
                .heartRateRecords(List.of())
                .build();
    }

    private FinishRequest.CadenceRecord cadence(int seq, double value) {
        return FinishRequest.CadenceRecord.builder()
                .seq(seq)
                .cadence(value)
                .createdAt(1_700_000_000_000L + seq)
                .caloriesIncrement(seq / 10.0)
                .build();
    }

    private FinishRequest.HeartRateRecord heartRate(int seq, int value) {
        return FinishRequest.HeartRateRecord.builder()
                .seq(seq)
                .heartRate(value)
                .createdAt(1_700_000_000_000L + seq)
                .build();
    }
}
