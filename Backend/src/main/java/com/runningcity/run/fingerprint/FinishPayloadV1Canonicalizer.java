package com.runningcity.run.fingerprint;

import com.runningcity.global.exception.BaseException;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.exception.RunResponseCode;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.function.ToIntFunction;

public final class FinishPayloadV1Canonicalizer {
    public static final short SCHEMA_VERSION = 1;

    private FinishPayloadV1Canonicalizer() {
    }

    public static CanonicalFinish canonicalize(FinishRequest request) {
        List<FinishRequest.GpsPoint> gps = sortedUnique(
                request.getGpsPoints(), FinishRequest.GpsPoint::getSeq
        );
        List<FinishRequest.CadenceRecord> cadence = sortedUnique(
                request.getCadenceRecords(), FinishRequest.CadenceRecord::getSeq
        );
        List<FinishRequest.HeartRateRecord> heartRate = sortedUnique(
                request.getHeartRateRecords(), FinishRequest.HeartRateRecord::getSeq
        );

        FinishRequest.Summary summary = request.getSummary();
        StringBuilder json = new StringBuilder(512);
        json.append('{')
                .append("\"schema_version\":").append(SCHEMA_VERSION).append(',')
                .append("\"start_time_epoch_ms\":").append(request.getStartTime()).append(',')
                .append("\"end_time_epoch_ms\":").append(request.getEndTime()).append(',')
                .append("\"summary\":{")
                .append("\"total_steps\":").append(integer(summary.getTotalSteps())).append(',')
                .append("\"total_distance_m\":").append(decimal(summary.getTotalDistance())).append(',')
                .append("\"total_calories\":").append(integer(summary.getTotalCalories())).append(',')
                .append("\"avg_heart_rate_bpm\":").append(integer(summary.getAvgHeartRate())).append(',')
                .append("\"duration_s\":").append(integer(summary.getDuration())).append(',')
                .append("\"avg_cadence_spm\":").append(integer(summary.getAvgCadence())).append(',')
                .append("\"avg_pace_s_per_km\":").append(integer(summary.getAvgPace())).append(',')
                .append("\"elevation_m\":").append(decimal(summary.getElevation()))
                .append("},\"gps_points\":[");
        appendGps(json, gps);
        json.append("],\"cadence_records\":[");
        appendCadence(json, cadence);
        json.append("],\"heart_rate_records\":[");
        appendHeartRate(json, heartRate);
        json.append("]}");

        String canonicalJson = json.toString();
        return new CanonicalFinish(
                SCHEMA_VERSION,
                canonicalJson,
                sha256(canonicalJson.getBytes(StandardCharsets.UTF_8))
        );
    }

    private static void appendGps(StringBuilder json, List<FinishRequest.GpsPoint> records) {
        for (int i = 0; i < records.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            FinishRequest.GpsPoint record = records.get(i);
            json.append('{')
                    .append("\"seq\":").append(record.getSeq()).append(',')
                    .append("\"latitude\":").append(decimal(record.getLatitude())).append(',')
                    .append("\"longitude\":").append(decimal(record.getLongitude())).append(',')
                    .append("\"altitude\":").append(decimal(
                            record.getAltitude() == null ? 0.0 : record.getAltitude()
                    )).append(',')
                    .append("\"speed\":").append(decimal(record.getSpeed())).append(',')
                    .append("\"created_at_epoch_ms\":").append(integer(record.getCreatedAt()))
                    .append('}');
        }
    }

    private static void appendCadence(
            StringBuilder json,
            List<FinishRequest.CadenceRecord> records
    ) {
        for (int i = 0; i < records.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            FinishRequest.CadenceRecord record = records.get(i);
            json.append('{')
                    .append("\"seq\":").append(record.getSeq()).append(',')
                    .append("\"cadence\":").append(decimal(record.getCadence())).append(',')
                    .append("\"created_at_epoch_ms\":").append(integer(record.getCreatedAt())).append(',')
                    .append("\"calories_increment\":").append(decimal(record.getCaloriesIncrement()))
                    .append('}');
        }
    }

    private static void appendHeartRate(
            StringBuilder json,
            List<FinishRequest.HeartRateRecord> records
    ) {
        for (int i = 0; i < records.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            FinishRequest.HeartRateRecord record = records.get(i);
            json.append('{')
                    .append("\"seq\":").append(record.getSeq()).append(',')
                    .append("\"heart_rate_bpm\":").append(record.getHeartRate()).append(',')
                    .append("\"created_at_epoch_ms\":").append(integer(record.getCreatedAt()))
                    .append('}');
        }
    }

    private static <T> List<T> sortedUnique(List<T> source, ToIntFunction<T> sequence) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        List<T> sorted = new ArrayList<>(source);
        sorted.sort(Comparator.comparingInt(sequence));
        Integer previous = null;
        for (T record : sorted) {
            int current = sequence.applyAsInt(record);
            if (previous != null && previous == current) {
                throw new BaseException(RunResponseCode.RECORD_SEQ_DUPLICATE);
            }
            previous = current;
        }
        return sorted;
    }

    private static String integer(Number value) {
        return value == null ? "null" : value.toString();
    }

    private static String decimal(double value) {
        return decimal(Double.valueOf(value));
    }

    private static String decimal(Double value) {
        if (value == null) {
            return "null";
        }
        if (!Double.isFinite(value)) {
            throw new BaseException(RunResponseCode.JSON_SERIALIZATION_FAILED);
        }
        BigDecimal normalized = BigDecimal.valueOf(value).stripTrailingZeros();
        return normalized.signum() == 0 ? "0" : normalized.toPlainString();
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    public record CanonicalFinish(short schemaVersion, String json, String sha256) {
    }
}
