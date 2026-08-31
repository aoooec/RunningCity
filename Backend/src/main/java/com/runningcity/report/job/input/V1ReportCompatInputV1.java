package com.runningcity.report.job.input;

import java.util.Set;

public record V1ReportCompatInputV1(
        Double totalDistanceMeters,
        Integer durationSeconds,
        Integer avgPaceSecondsPerKm,
        Integer avgHeartRateBpm,
        Double elevationGainMeters,
        String fitnessLevel,
        Double targetDistanceKm,
        Integer restingHeartRateBpm
) {
    public static final String INPUT_KIND = "V1_REPORT_COMPAT";
    public static final int SCHEMA_VERSION = 1;

    private static final Set<String> FITNESS_LEVELS = Set.of(
            "BEGINNER", "INTERMEDIATE", "ADVANCED", "EXPERT", "ELITE"
    );

    public V1ReportCompatInputV1 {
        requireFiniteNonNegative(totalDistanceMeters, "totalDistanceMeters");
        requireNonNegative(durationSeconds, "durationSeconds");
        requireNonNegative(avgPaceSecondsPerKm, "avgPaceSecondsPerKm");
        requireNonNegative(avgHeartRateBpm, "avgHeartRateBpm");
        requireFiniteNonNegative(elevationGainMeters, "elevationGainMeters");
        requireFiniteNonNegative(targetDistanceKm, "targetDistanceKm");
        requireNonNegative(restingHeartRateBpm, "restingHeartRateBpm");
        if (fitnessLevel == null || !FITNESS_LEVELS.contains(fitnessLevel)) {
            throw new IllegalArgumentException("fitnessLevel is not allowlisted");
        }
    }

    private static void requireFiniteNonNegative(Double value, String field) {
        if (value != null && (!Double.isFinite(value) || value < 0.0)) {
            throw new IllegalArgumentException(field + " must be finite and non-negative");
        }
    }

    private static void requireNonNegative(Integer value, String field) {
        if (value != null && value < 0) {
            throw new IllegalArgumentException(field + " must be non-negative");
        }
    }
}
