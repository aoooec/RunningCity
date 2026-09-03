package com.runningcity.report.coaching.envelope;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.DistanceOutcome;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.PerceivedEffort;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.ReflectionTerminal;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.Satisfaction;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.Direction;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.NoProposalReason;

import java.util.Objects;

public final class DistanceEnvelopeCalculator {
    static final long PRODUCT_MIN_METRES = 1_000L;
    static final long PRODUCT_MAX_METRES = 40_000L;
    private static final long MAX_SINGLE_INCREASE_METRES = 1_000L;
    private static final long HUNDRED_PERCENT = 100L;
    private static final long INCREASE_PERCENT = 110L;
    private static final long REDUCE_FLOOR_PERCENT = 90L;

    public DistanceEnvelopeResult calculate(DistanceEnvelopeInput input) {
        Objects.requireNonNull(input, "input is required");

        if (input.distanceOutcome() == DistanceOutcome.MISSING) {
            return DistanceEnvelopeResult.reportOnly(NoProposalReason.DISTANCE_MISSING);
        }
        if (input.distanceOutcome() == DistanceOutcome.INVALID) {
            return DistanceEnvelopeResult.reportOnly(NoProposalReason.DISTANCE_INVALID);
        }

        long current = input.currentDistanceMetres();
        if (current < PRODUCT_MIN_METRES) {
            return DistanceEnvelopeResult.reportOnly(
                    NoProposalReason.BASELINE_BELOW_PRODUCT_MIN
            );
        }
        if (current > PRODUCT_MAX_METRES) {
            return DistanceEnvelopeResult.reportOnly(
                    NoProposalReason.BASELINE_ABOVE_PRODUCT_MAX
            );
        }

        long baseline = floorToGrid(current);
        if (baseline < PRODUCT_MIN_METRES || baseline > PRODUCT_MAX_METRES) {
            return DistanceEnvelopeResult.reportOnly(NoProposalReason.NO_TARGET_ON_GRID);
        }

        Direction direction = direction(input);
        return switch (direction) {
            case INCREASE_ALLOWED -> increase(input, current, baseline);
            case MAINTAIN_ONLY -> DistanceEnvelopeResult.envelope(
                    Direction.MAINTAIN_ONLY, baseline, baseline
            );
            case REDUCE_OR_MAINTAIN -> reduce(current, baseline);
            case NOT_APPLICABLE -> throw new IllegalStateException(
                    "available distance must have an envelope direction"
            );
        };
    }

    private DistanceEnvelopeResult increase(
            DistanceEnvelopeInput input,
            long current,
            long baseline
    ) {
        Long anchor = input.prior30DayMaxDistanceMetres();
        if (anchor == null) {
            return DistanceEnvelopeResult.envelope(
                    Direction.INCREASE_ALLOWED, baseline, baseline
            );
        }

        long currentPercentCap = floorRatio(current, INCREASE_PERCENT, HUNDRED_PERCENT);
        long singleIncreaseCap = Math.addExact(current, MAX_SINGLE_INCREASE_METRES);
        long anchorPercentCap = floorRatio(anchor, INCREASE_PERCENT, HUNDRED_PERCENT);
        long rawUpper = Math.min(
                Math.min(currentPercentCap, singleIncreaseCap),
                Math.min(anchorPercentCap, PRODUCT_MAX_METRES)
        );
        long upper = floorToGrid(rawUpper);
        if (upper < baseline) {
            upper = baseline;
        }
        return DistanceEnvelopeResult.envelope(
                Direction.INCREASE_ALLOWED, baseline, upper
        );
    }

    private DistanceEnvelopeResult reduce(long current, long baseline) {
        long percentFloor = ceilRatio(current, REDUCE_FLOOR_PERCENT, HUNDRED_PERCENT);
        long singleDecreaseFloor = Math.subtractExact(current, MAX_SINGLE_INCREASE_METRES);
        long rawLower = Math.max(
                Math.max(percentFloor, singleDecreaseFloor),
                PRODUCT_MIN_METRES
        );
        long lower = ceilToGrid(rawLower);
        if (lower > baseline) {
            lower = baseline;
        }
        return DistanceEnvelopeResult.envelope(
                Direction.REDUCE_OR_MAINTAIN, lower, baseline
        );
    }

    private Direction direction(DistanceEnvelopeInput input) {
        if (input.reflectionTerminal() != ReflectionTerminal.SUBMITTED) {
            return Direction.MAINTAIN_ONLY;
        }
        PerceivedEffort effort = input.perceivedEffort();
        Satisfaction satisfaction = input.satisfaction();
        if (effort == PerceivedEffort.HARD
                || effort == PerceivedEffort.VERY_HARD
                || satisfaction == Satisfaction.DISSATISFIED) {
            return Direction.REDUCE_OR_MAINTAIN;
        }
        if ((effort == PerceivedEffort.VERY_EASY || effort == PerceivedEffort.EASY)
                && satisfaction == Satisfaction.SATISFIED) {
            return Direction.INCREASE_ALLOWED;
        }
        return Direction.MAINTAIN_ONLY;
    }

    private long floorRatio(long value, long numerator, long denominator) {
        return Math.floorDiv(Math.multiplyExact(value, numerator), denominator);
    }

    private long ceilRatio(long value, long numerator, long denominator) {
        long product = Math.multiplyExact(value, numerator);
        return Math.floorDiv(Math.addExact(product, denominator - 1L), denominator);
    }

    private long floorToGrid(long value) {
        return value - Math.floorMod(value, DistanceEnvelopeResult.TARGET_GRID_METRES);
    }

    private long ceilToGrid(long value) {
        long remainder = Math.floorMod(value, DistanceEnvelopeResult.TARGET_GRID_METRES);
        if (remainder == 0L) {
            return value;
        }
        return Math.addExact(
                value, DistanceEnvelopeResult.TARGET_GRID_METRES - remainder
        );
    }
}
