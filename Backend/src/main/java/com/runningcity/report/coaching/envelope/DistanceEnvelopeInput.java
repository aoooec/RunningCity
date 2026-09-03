package com.runningcity.report.coaching.envelope;

import java.util.Objects;

public record DistanceEnvelopeInput(
        DistanceOutcome distanceOutcome,
        Long currentDistanceMetres,
        ReflectionTerminal reflectionTerminal,
        PerceivedEffort perceivedEffort,
        Satisfaction satisfaction,
        Long prior30DayMaxDistanceMetres
) {
    public DistanceEnvelopeInput {
        Objects.requireNonNull(distanceOutcome, "distanceOutcome is required");
        Objects.requireNonNull(reflectionTerminal, "reflectionTerminal is required");

        if (distanceOutcome == DistanceOutcome.AVAILABLE && currentDistanceMetres == null) {
            throw new IllegalArgumentException("available distance requires a current value");
        }
        if (distanceOutcome != DistanceOutcome.AVAILABLE && currentDistanceMetres != null) {
            throw new IllegalArgumentException("non-available distance cannot carry a current value");
        }
        if (prior30DayMaxDistanceMetres != null && prior30DayMaxDistanceMetres < 0) {
            throw new IllegalArgumentException("prior distance anchor cannot be negative");
        }

        if (reflectionTerminal == ReflectionTerminal.SUBMITTED) {
            Objects.requireNonNull(perceivedEffort, "submitted reflection requires effort");
            Objects.requireNonNull(satisfaction, "submitted reflection requires satisfaction");
        } else if (perceivedEffort != null || satisfaction != null) {
            throw new IllegalArgumentException(
                    "skip or timeout cannot carry submitted reflection values"
            );
        }
    }

    public enum DistanceOutcome {
        AVAILABLE,
        MISSING,
        INVALID
    }

    public enum ReflectionTerminal {
        SUBMITTED,
        SKIPPED_BY_USER,
        TIMED_OUT
    }

    public enum PerceivedEffort {
        VERY_EASY(1),
        EASY(2),
        MODERATE(3),
        HARD(4),
        VERY_HARD(5);

        private final int code;

        PerceivedEffort(int code) {
            this.code = code;
        }

        public int code() {
            return code;
        }

        public static PerceivedEffort fromCode(int code) {
            return switch (code) {
                case 1 -> VERY_EASY;
                case 2 -> EASY;
                case 3 -> MODERATE;
                case 4 -> HARD;
                case 5 -> VERY_HARD;
                default -> throw new IllegalArgumentException(
                        "perceived effort must be between 1 and 5"
                );
            };
        }
    }

    public enum Satisfaction {
        DISSATISFIED(1),
        NEUTRAL(2),
        SATISFIED(3);

        private final int code;

        Satisfaction(int code) {
            this.code = code;
        }

        public int code() {
            return code;
        }

        public static Satisfaction fromCode(int code) {
            return switch (code) {
                case 1 -> DISSATISFIED;
                case 2 -> NEUTRAL;
                case 3 -> SATISFIED;
                default -> throw new IllegalArgumentException(
                        "satisfaction must be between 1 and 3"
                );
            };
        }
    }
}
