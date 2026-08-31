package com.runningcity.report.job.input;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class V1ReportCompatCanonicalizer {
    private V1ReportCompatCanonicalizer() {
    }

    public static CanonicalInput canonicalize(V1ReportCompatInputV1 input) {
        String json = "{" +
                "\"avg_heart_rate_bpm\":" + integer(input.avgHeartRateBpm()) + "," +
                "\"avg_pace_s_per_km\":" + integer(input.avgPaceSecondsPerKm()) + "," +
                "\"duration_s\":" + integer(input.durationSeconds()) + "," +
                "\"elevation_gain_m\":" + decimal(input.elevationGainMeters()) + "," +
                "\"fitness_level\":\"" + input.fitnessLevel() + "\"," +
                "\"resting_heart_rate_bpm\":" + integer(input.restingHeartRateBpm()) + "," +
                "\"target_distance_km\":" + decimal(input.targetDistanceKm()) + "," +
                "\"total_distance_m\":" + decimal(input.totalDistanceMeters()) +
                "}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        return new CanonicalInput(json, sha256(bytes));
    }

    private static String integer(Integer value) {
        return value == null ? "null" : value.toString();
    }

    private static String decimal(Double value) {
        if (value == null) {
            return "null";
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

    public record CanonicalInput(String json, String sha256) {
    }
}
