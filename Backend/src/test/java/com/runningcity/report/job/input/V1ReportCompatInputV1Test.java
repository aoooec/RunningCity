package com.runningcity.report.job.input;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class V1ReportCompatInputV1Test {
    @Test
    void canonicalizationIsStableAndContainsOnlyAllowlistedScalars() {
        V1ReportCompatInputV1 input = new V1ReportCompatInputV1(
                5000.0, 1800, 360, 145, 12.5,
                "INTERMEDIATE", 10.0, 58
        );

        V1ReportCompatCanonicalizer.CanonicalInput first =
                V1ReportCompatCanonicalizer.canonicalize(input);
        V1ReportCompatCanonicalizer.CanonicalInput second =
                V1ReportCompatCanonicalizer.canonicalize(input);

        assertEquals(first, second);
        assertEquals(64, first.sha256().length());
        assertEquals(
                "{\"avg_heart_rate_bpm\":145,\"avg_pace_s_per_km\":360,"
                        + "\"duration_s\":1800,\"elevation_gain_m\":12.5,"
                        + "\"fitness_level\":\"INTERMEDIATE\","
                        + "\"resting_heart_rate_bpm\":58,"
                        + "\"target_distance_km\":10,\"total_distance_m\":5000}",
                first.json()
        );
        for (String forbidden : new String[]{
                "gps", "route", "cadence", "records", "prompt", "content", "secret"
        }) {
            assertFalse(first.json().contains(forbidden));
        }
    }

    @Test
    void rejectsNonAllowlistedOrInvalidValues() {
        assertThrows(IllegalArgumentException.class, () -> input("beginner", 1.0));
        assertThrows(IllegalArgumentException.class, () -> input("BEGINNER", -1.0));
        assertThrows(IllegalArgumentException.class, () -> input("BEGINNER", Double.NaN));
    }

    private V1ReportCompatInputV1 input(String fitnessLevel, Double distance) {
        return new V1ReportCompatInputV1(
                distance, 1, 1, null, 0.0, fitnessLevel, 1.0, null
        );
    }
}
