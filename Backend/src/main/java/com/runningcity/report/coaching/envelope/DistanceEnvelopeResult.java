package com.runningcity.report.coaching.envelope;

import java.util.Objects;

public record DistanceEnvelopeResult(
        String policyVersion,
        DecisionKind decisionKind,
        Direction direction,
        Metric metric,
        Unit unit,
        Operator operator,
        long targetGridMetres,
        Long inclusiveLowerBoundMetres,
        Long inclusiveUpperBoundMetres,
        NoProposalReason noProposalReason
) {
    public static final String POLICY_VERSION = "RCV2-DISTANCE-ENVELOPE-001";
    public static final long TARGET_GRID_METRES = 100L;

    public DistanceEnvelopeResult {
        if (!POLICY_VERSION.equals(policyVersion)) {
            throw new IllegalArgumentException("unsupported distance envelope policy version");
        }
        Objects.requireNonNull(decisionKind, "decisionKind is required");
        Objects.requireNonNull(direction, "direction is required");
        Objects.requireNonNull(metric, "metric is required");
        Objects.requireNonNull(unit, "unit is required");
        Objects.requireNonNull(operator, "operator is required");
        if (metric != Metric.DISTANCE || unit != Unit.METRES || operator != Operator.GTE
                || targetGridMetres != TARGET_GRID_METRES) {
            throw new IllegalArgumentException("invalid distance envelope result contract");
        }

        if (decisionKind == DecisionKind.ENVELOPE) {
            if (direction == Direction.NOT_APPLICABLE
                    || inclusiveLowerBoundMetres == null
                    || inclusiveUpperBoundMetres == null
                    || noProposalReason != null) {
                throw new IllegalArgumentException("invalid envelope result shape");
            }
            if (inclusiveLowerBoundMetres > inclusiveUpperBoundMetres
                    || inclusiveLowerBoundMetres % TARGET_GRID_METRES != 0
                    || inclusiveUpperBoundMetres % TARGET_GRID_METRES != 0) {
                throw new IllegalArgumentException("invalid envelope bounds");
            }
        } else if (direction != Direction.NOT_APPLICABLE
                || inclusiveLowerBoundMetres != null
                || inclusiveUpperBoundMetres != null
                || noProposalReason == null) {
            throw new IllegalArgumentException("invalid report-only result shape");
        }
    }

    public static DistanceEnvelopeResult envelope(
            Direction direction,
            long inclusiveLowerBoundMetres,
            long inclusiveUpperBoundMetres
    ) {
        return new DistanceEnvelopeResult(
                POLICY_VERSION,
                DecisionKind.ENVELOPE,
                direction,
                Metric.DISTANCE,
                Unit.METRES,
                Operator.GTE,
                TARGET_GRID_METRES,
                inclusiveLowerBoundMetres,
                inclusiveUpperBoundMetres,
                null
        );
    }

    public static DistanceEnvelopeResult reportOnly(NoProposalReason reason) {
        return new DistanceEnvelopeResult(
                POLICY_VERSION,
                DecisionKind.REPORT_ONLY,
                Direction.NOT_APPLICABLE,
                Metric.DISTANCE,
                Unit.METRES,
                Operator.GTE,
                TARGET_GRID_METRES,
                null,
                null,
                reason
        );
    }

    public enum DecisionKind {
        ENVELOPE,
        REPORT_ONLY
    }

    public enum Direction {
        INCREASE_ALLOWED,
        MAINTAIN_ONLY,
        REDUCE_OR_MAINTAIN,
        NOT_APPLICABLE
    }

    public enum Metric {
        DISTANCE
    }

    public enum Unit {
        METRES
    }

    public enum Operator {
        GTE
    }

    public enum NoProposalReason {
        DISTANCE_MISSING,
        DISTANCE_INVALID,
        BASELINE_BELOW_PRODUCT_MIN,
        BASELINE_ABOVE_PRODUCT_MAX,
        NO_TARGET_ON_GRID
    }
}
