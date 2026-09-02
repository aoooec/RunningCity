package com.runningcity.run.analysis.distance;

import java.util.Objects;

public record DistanceFact(
        Source source,
        Unit unit,
        Status status,
        Long canonicalMetres,
        Reason reason
) {

    public DistanceFact {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(unit, "unit must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(reason, "reason must not be null");

        switch (status) {
            case AVAILABLE -> {
                if (canonicalMetres == null || canonicalMetres < 0 || reason != Reason.NONE) {
                    throw new IllegalArgumentException("invalid available distance fact");
                }
            }
            case MISSING -> {
                if (canonicalMetres != null || reason != Reason.SOURCE_MISSING) {
                    throw new IllegalArgumentException("invalid missing distance fact");
                }
            }
            case INVALID -> {
                if (canonicalMetres != null || !reason.isInvalidReason()) {
                    throw new IllegalArgumentException("invalid rejected distance fact");
                }
            }
        }
    }

    public static DistanceFact available(long canonicalMetres) {
        return new DistanceFact(
                Source.ROUTE_DERIVED,
                Unit.METRES,
                Status.AVAILABLE,
                canonicalMetres,
                Reason.NONE
        );
    }

    public static DistanceFact missing() {
        return new DistanceFact(
                Source.ROUTE_DERIVED,
                Unit.METRES,
                Status.MISSING,
                null,
                Reason.SOURCE_MISSING
        );
    }

    public static DistanceFact invalid(Reason reason) {
        return new DistanceFact(
                Source.ROUTE_DERIVED,
                Unit.METRES,
                Status.INVALID,
                null,
                reason
        );
    }

    public enum Source {
        ROUTE_DERIVED
    }

    public enum Unit {
        METRES
    }

    public enum Status {
        AVAILABLE,
        MISSING,
        INVALID
    }

    public enum Reason {
        NONE,
        SOURCE_MISSING,
        NON_FINITE,
        NEGATIVE,
        OUT_OF_RANGE;

        private boolean isInvalidReason() {
            return this == NON_FINITE || this == NEGATIVE || this == OUT_OF_RANGE;
        }
    }
}
