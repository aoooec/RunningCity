package com.runningcity.run.analysis.distance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DistanceFactCanonicalizerTest {

    private final DistanceFactCanonicalizer canonicalizer = new DistanceFactCanonicalizer();

    @ParameterizedTest(name = "{0}")
    @MethodSource("distanceFactFixture")
    void canonicalizesDeterministicFixture(
            String caseName,
            Double input,
            DistanceFact.Status expectedStatus,
            DistanceFact.Reason expectedReason,
            Long expectedMetres
    ) {
        DistanceFact result = canonicalizer.canonicalize(input);

        assertThat(result.source()).isEqualTo(DistanceFact.Source.ROUTE_DERIVED);
        assertThat(result.unit()).isEqualTo(DistanceFact.Unit.METRES);
        assertThat(result.status()).isEqualTo(expectedStatus);
        assertThat(result.reason()).isEqualTo(expectedReason);
        assertThat(result.canonicalMetres()).isEqualTo(expectedMetres);
    }

    @Test
    void repeatedConversionIsDeterministic() {
        DistanceFact expected = canonicalizer.canonicalize(1234.50);

        assertThat(Stream.generate(() -> canonicalizer.canonicalize(1234.50)).limit(20))
                .containsOnly(expected);
    }

    @Test
    void rejectsContradictoryResultShapes() {
        assertThatThrownBy(() -> DistanceFact.available(-1L))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> DistanceFact.invalid(DistanceFact.Reason.NONE))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new DistanceFact(
                DistanceFact.Source.ROUTE_DERIVED,
                DistanceFact.Unit.METRES,
                DistanceFact.Status.AVAILABLE,
                null,
                DistanceFact.Reason.NONE
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new DistanceFact(
                DistanceFact.Source.ROUTE_DERIVED,
                DistanceFact.Unit.METRES,
                DistanceFact.Status.MISSING,
                null,
                DistanceFact.Reason.NON_FINITE
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new DistanceFact(
                DistanceFact.Source.ROUTE_DERIVED,
                DistanceFact.Unit.METRES,
                DistanceFact.Status.INVALID,
                1L,
                DistanceFact.Reason.OUT_OF_RANGE
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private static Stream<Arguments> distanceFactFixture() {
        return Stream.of(
                fixture("missing source", null, DistanceFact.Status.MISSING,
                        DistanceFact.Reason.SOURCE_MISSING, null),
                fixture("not a number", Double.NaN, DistanceFact.Status.INVALID,
                        DistanceFact.Reason.NON_FINITE, null),
                fixture("positive infinity", Double.POSITIVE_INFINITY, DistanceFact.Status.INVALID,
                        DistanceFact.Reason.NON_FINITE, null),
                fixture("negative infinity", Double.NEGATIVE_INFINITY, DistanceFact.Status.INVALID,
                        DistanceFact.Reason.NON_FINITE, null),
                fixture("negative finite", -0.1, DistanceFact.Status.INVALID,
                        DistanceFact.Reason.NEGATIVE, null),
                fixture("negative zero", -0.0, DistanceFact.Status.AVAILABLE,
                        DistanceFact.Reason.NONE, 0L),
                fixture("zero", 0.0, DistanceFact.Status.AVAILABLE,
                        DistanceFact.Reason.NONE, 0L),
                fixture("below half metre", 0.49, DistanceFact.Status.AVAILABLE,
                        DistanceFact.Reason.NONE, 0L),
                fixture("half metre rounds up", 0.50, DistanceFact.Status.AVAILABLE,
                        DistanceFact.Reason.NONE, 1L),
                fixture("fraction rounds down", 1234.49, DistanceFact.Status.AVAILABLE,
                        DistanceFact.Reason.NONE, 1234L),
                fixture("fraction rounds up", 1234.50, DistanceFact.Status.AVAILABLE,
                        DistanceFact.Reason.NONE, 1235L),
                fixture("canonical range overflow", Double.MAX_VALUE, DistanceFact.Status.INVALID,
                        DistanceFact.Reason.OUT_OF_RANGE, null)
        );
    }

    private static Arguments fixture(
            String caseName,
            Double input,
            DistanceFact.Status status,
            DistanceFact.Reason reason,
            Long canonicalMetres
    ) {
        return Arguments.of(caseName, input, status, reason, canonicalMetres);
    }
}
