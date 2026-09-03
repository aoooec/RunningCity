package com.runningcity.report.coaching.envelope;

import org.junit.jupiter.api.Test;

import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.DistanceOutcome.AVAILABLE;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.DistanceOutcome.MISSING;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.PerceivedEffort.VERY_EASY;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.ReflectionTerminal.SKIPPED_BY_USER;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.ReflectionTerminal.SUBMITTED;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.Satisfaction.DISSATISFIED;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.Satisfaction.SATISFIED;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.Direction.INCREASE_ALLOWED;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.Direction.REDUCE_OR_MAINTAIN;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DistanceEnvelopeCalculatorTest {
    private final DistanceEnvelopeCalculator calculator = new DistanceEnvelopeCalculator();

    @Test
    void increaseUsesCurrentAndAnchorTenPercentCaps() {
        DistanceEnvelopeResult result = calculator.calculate(input(
                AVAILABLE, 5_000L, SUBMITTED, VERY_EASY, SATISFIED, 5_000L
        ));

        assertEnvelope(result, INCREASE_ALLOWED, 5_000L, 5_500L);
    }

    @Test
    void dissatisfiedSignalNarrowsEasyEffortToReduceOrMaintain() {
        DistanceEnvelopeResult result = calculator.calculate(input(
                AVAILABLE, 5_000L, SUBMITTED, VERY_EASY, DISSATISFIED, 5_000L
        ));

        assertEnvelope(result, REDUCE_OR_MAINTAIN, 4_500L, 5_000L);
    }

    @Test
    void missingDistanceReturnsReportOnlyWithStableReason() {
        DistanceEnvelopeResult result = calculator.calculate(input(
                MISSING, null, SKIPPED_BY_USER, null, null, null
        ));

        assertThat(result.decisionKind())
                .isEqualTo(DistanceEnvelopeResult.DecisionKind.REPORT_ONLY);
        assertThat(result.direction())
                .isEqualTo(DistanceEnvelopeResult.Direction.NOT_APPLICABLE);
        assertThat(result.inclusiveLowerBoundMetres()).isNull();
        assertThat(result.inclusiveUpperBoundMetres()).isNull();
        assertThat(result.noProposalReason()).isEqualTo(DISTANCE_MISSING);
    }

    @Test
    void submittedReflectionRequiresBothTypedValues() {
        assertThatThrownBy(() -> input(
                AVAILABLE, 5_000L, SUBMITTED, null, SATISFIED, 5_000L
        )).isInstanceOf(NullPointerException.class)
                .hasMessage("submitted reflection requires effort");
        assertThatThrownBy(() -> DistanceEnvelopeInput.PerceivedEffort.fromCode(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DistanceEnvelopeInput.Satisfaction.fromCode(4))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void negativeAndOverflowingAnchorsAreInvariantFailures() {
        assertThatThrownBy(() -> input(
                AVAILABLE, 5_000L, SUBMITTED, VERY_EASY, SATISFIED, -1L
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("prior distance anchor cannot be negative");

        DistanceEnvelopeInput overflowing = input(
                AVAILABLE, 5_000L, SUBMITTED, VERY_EASY, SATISFIED, Long.MAX_VALUE
        );
        assertThatThrownBy(() -> calculator.calculate(overflowing))
                .isInstanceOf(ArithmeticException.class);
    }

    private DistanceEnvelopeInput input(
            DistanceEnvelopeInput.DistanceOutcome distanceOutcome,
            Long currentDistanceMetres,
            DistanceEnvelopeInput.ReflectionTerminal reflectionTerminal,
            DistanceEnvelopeInput.PerceivedEffort perceivedEffort,
            DistanceEnvelopeInput.Satisfaction satisfaction,
            Long prior30DayMaxDistanceMetres
    ) {
        return new DistanceEnvelopeInput(
                distanceOutcome,
                currentDistanceMetres,
                reflectionTerminal,
                perceivedEffort,
                satisfaction,
                prior30DayMaxDistanceMetres
        );
    }

    private void assertEnvelope(
            DistanceEnvelopeResult result,
            DistanceEnvelopeResult.Direction direction,
            long lower,
            long upper
    ) {
        assertThat(result.policyVersion()).isEqualTo(DistanceEnvelopeResult.POLICY_VERSION);
        assertThat(result.decisionKind())
                .isEqualTo(DistanceEnvelopeResult.DecisionKind.ENVELOPE);
        assertThat(result.direction()).isEqualTo(direction);
        assertThat(result.metric()).isEqualTo(DistanceEnvelopeResult.Metric.DISTANCE);
        assertThat(result.unit()).isEqualTo(DistanceEnvelopeResult.Unit.METRES);
        assertThat(result.operator()).isEqualTo(DistanceEnvelopeResult.Operator.GTE);
        assertThat(result.targetGridMetres())
                .isEqualTo(DistanceEnvelopeResult.TARGET_GRID_METRES);
        assertThat(result.inclusiveLowerBoundMetres()).isEqualTo(lower);
        assertThat(result.inclusiveUpperBoundMetres()).isEqualTo(upper);
        assertThat(result.noProposalReason()).isNull();
    }
}
