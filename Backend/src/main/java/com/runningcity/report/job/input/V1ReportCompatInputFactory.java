package com.runningcity.report.job.input;

public final class V1ReportCompatInputFactory {
    public FreezeDecision fromPersisted(PersistedSource source) {
        boolean valid = isNonNegativeFinite(source.totalDistanceMeters())
                && isNonNegative(source.durationSeconds())
                && isNonNegative(source.avgPaceSecondsPerKm())
                && isNonNegative(source.avgHeartRateBpm())
                && isNonNegativeFinite(source.elevationGainMeters());
        V1ReportCompatInputV1 input = new V1ReportCompatInputV1(
                sanitize(source.totalDistanceMeters()),
                sanitize(source.durationSeconds()),
                sanitize(source.avgPaceSecondsPerKm()),
                sanitize(source.avgHeartRateBpm()),
                sanitize(source.elevationGainMeters()),
                source.fitnessLevel(),
                source.targetDistanceKm().doubleValue(),
                source.restingHeartRateBpm()
        );
        return new FreezeDecision(input, valid);
    }

    private boolean isNonNegativeFinite(Double value) {
        return value == null || (Double.isFinite(value) && value >= 0.0);
    }

    private boolean isNonNegative(Integer value) {
        return value == null || value >= 0;
    }

    private Double sanitize(Double value) {
        return isNonNegativeFinite(value) ? value : null;
    }

    private Integer sanitize(Integer value) {
        return isNonNegative(value) ? value : null;
    }

    public record FreezeDecision(V1ReportCompatInputV1 input, boolean valid) {
    }

    public record PersistedSource(
            long sessionId,
            long userId,
            String type,
            String deviceType,
            Double totalDistanceMeters,
            Integer durationSeconds,
            Integer avgPaceSecondsPerKm,
            Integer avgHeartRateBpm,
            Double elevationGainMeters,
            String fitnessLevel,
            Float targetDistanceKm,
            Integer restingHeartRateBpm
    ) {
    }
}
