package com.runningcity.report.coaching.envelope;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.stream.Stream;

import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.DistanceOutcome.AVAILABLE;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.DistanceOutcome.INVALID;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.DistanceOutcome.MISSING;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.ReflectionTerminal.SKIPPED_BY_USER;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.ReflectionTerminal.SUBMITTED;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeInput.ReflectionTerminal.TIMED_OUT;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.DecisionKind.ENVELOPE;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.DecisionKind.REPORT_ONLY;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.Direction.INCREASE_ALLOWED;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.Direction.MAINTAIN_ONLY;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.Direction.NOT_APPLICABLE;
import static com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.Direction.REDUCE_OR_MAINTAIN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DistanceEnvelopePolicyMatrixTest {
    private static final Path FIXTURE = Path.of(
            "..", "docs", "v2", "fixtures", "distance-envelope-001.json"
    );
    private static final Path PRODUCTION_PACKAGE = Path.of(
            "src", "main", "java", "com", "runningcity", "report", "coaching", "envelope"
    );

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DistanceEnvelopeCalculator calculator = new DistanceEnvelopeCalculator();

    @Test
    void everyVersionedFixtureCaseExecutesAgainstTheProductionCalculator()
            throws IOException {
        JsonNode document = objectMapper.readTree(FIXTURE.toFile());

        assertThat(document.path("policy_version").asText())
                .isEqualTo(DistanceEnvelopeResult.POLICY_VERSION);
        assertThat(document.path("cases")).hasSize(16);
        for (JsonNode fixtureCase : document.path("cases")) {
            String caseId = fixtureCase.path("id").asText();
            DistanceEnvelopeResult actual = calculator.calculate(
                    inputFrom(fixtureCase.path("input"))
            );
            assertExpected(caseId, actual, fixtureCase.path("expected"));
        }
    }

    @Test
    void allFiveByThreeSubmittedReflectionCombinationsUseTheExactPrecedence() {
        for (DistanceEnvelopeInput.PerceivedEffort effort
                : DistanceEnvelopeInput.PerceivedEffort.values()) {
            for (DistanceEnvelopeInput.Satisfaction satisfaction
                    : DistanceEnvelopeInput.Satisfaction.values()) {
                DistanceEnvelopeResult actual = calculator.calculate(new DistanceEnvelopeInput(
                        AVAILABLE,
                        5_000L,
                        SUBMITTED,
                        effort,
                        satisfaction,
                        5_000L
                ));
                DistanceEnvelopeResult.Direction expected = expectedDirection(
                        effort, satisfaction
                );
                assertThat(actual.direction())
                        .as("effort=%s satisfaction=%s", effort, satisfaction)
                        .isEqualTo(expected);
                assertBoundsForDirection(actual, expected);
            }
        }
    }

    @Test
    void skipTimeoutDomainGridAndCapBoundariesAreExact() {
        assertEnvelope(
                calculate(1_235L, SUBMITTED, 1, 3, 1_200L),
                INCREASE_ALLOWED, 1_200L, 1_300L
        );
        assertEnvelope(
                calculate(10_000L, SUBMITTED, 2, 3, 10_000L),
                INCREASE_ALLOWED, 10_000L, 11_000L
        );
        assertEnvelope(
                calculate(5_000L, SUBMITTED, 1, 3, null),
                INCREASE_ALLOWED, 5_000L, 5_000L
        );
        assertEnvelope(
                calculate(1_000L, SUBMITTED, 5, 2, 1_000L),
                REDUCE_OR_MAINTAIN, 1_000L, 1_000L
        );
        assertEnvelope(
                calculate(40_000L, SUBMITTED, 1, 3, 40_000L),
                INCREASE_ALLOWED, 40_000L, 40_000L
        );
        assertEnvelope(
                calculator.calculate(new DistanceEnvelopeInput(
                        AVAILABLE, 5_000L, SKIPPED_BY_USER, null, null, 9_000L
                )),
                MAINTAIN_ONLY, 5_000L, 5_000L
        );
        assertEnvelope(
                calculator.calculate(new DistanceEnvelopeInput(
                        AVAILABLE, 5_000L, TIMED_OUT, null, null, 9_000L
                )),
                MAINTAIN_ONLY, 5_000L, 5_000L
        );

        assertReportOnly(
                calculator.calculate(new DistanceEnvelopeInput(
                        AVAILABLE, 999L, SKIPPED_BY_USER, null, null, null
                )),
                DistanceEnvelopeResult.NoProposalReason.BASELINE_BELOW_PRODUCT_MIN
        );
        assertReportOnly(
                calculator.calculate(new DistanceEnvelopeInput(
                        AVAILABLE, 40_001L, SKIPPED_BY_USER, null, null, null
                )),
                DistanceEnvelopeResult.NoProposalReason.BASELINE_ABOVE_PRODUCT_MAX
        );
        assertReportOnly(
                calculator.calculate(new DistanceEnvelopeInput(
                        MISSING, null, SKIPPED_BY_USER, null, null, null
                )),
                DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING
        );
        assertReportOnly(
                calculator.calculate(new DistanceEnvelopeInput(
                        INVALID, null, TIMED_OUT, null, null, null
                )),
                DistanceEnvelopeResult.NoProposalReason.DISTANCE_INVALID
        );
    }

    @Test
    void invalidSourceCombinationsAndOverflowFailInsteadOfReturningReportOnly() {
        assertThatThrownBy(() -> calculator.calculate(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DistanceEnvelopeInput(
                null, null, SKIPPED_BY_USER, null, null, null
        )).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DistanceEnvelopeInput(
                AVAILABLE, 5_000L, null, null, null, null
        )).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DistanceEnvelopeInput(
                AVAILABLE, null, SKIPPED_BY_USER, null, null, null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DistanceEnvelopeInput(
                MISSING, 5_000L, SKIPPED_BY_USER, null, null, null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DistanceEnvelopeInput(
                INVALID, 5_000L, TIMED_OUT, null, null, null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DistanceEnvelopeInput(
                AVAILABLE, 5_000L, SUBMITTED, null,
                DistanceEnvelopeInput.Satisfaction.SATISFIED, null
        )).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DistanceEnvelopeInput(
                AVAILABLE, 5_000L, SUBMITTED,
                DistanceEnvelopeInput.PerceivedEffort.EASY, null, null
        )).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DistanceEnvelopeInput(
                AVAILABLE, 5_000L, SKIPPED_BY_USER,
                DistanceEnvelopeInput.PerceivedEffort.EASY,
                DistanceEnvelopeInput.Satisfaction.SATISFIED,
                null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DistanceEnvelopeInput(
                AVAILABLE, 5_000L, TIMED_OUT,
                DistanceEnvelopeInput.PerceivedEffort.EASY, null, null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DistanceEnvelopeInput(
                AVAILABLE, 5_000L, SUBMITTED,
                DistanceEnvelopeInput.PerceivedEffort.EASY,
                DistanceEnvelopeInput.Satisfaction.SATISFIED,
                -1L
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DistanceEnvelopeInput.DistanceOutcome.valueOf("UNKNOWN"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DistanceEnvelopeInput.ReflectionTerminal.valueOf("UNKNOWN"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DistanceEnvelopeInput.PerceivedEffort.fromCode(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DistanceEnvelopeInput.PerceivedEffort.fromCode(6))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DistanceEnvelopeInput.Satisfaction.fromCode(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DistanceEnvelopeInput.Satisfaction.fromCode(4))
                .isInstanceOf(IllegalArgumentException.class);

        DistanceEnvelopeInput overflowingAnchor = submittedInput(
                5_000L, 1, 3, Long.MAX_VALUE
        );
        assertThatThrownBy(() -> calculator.calculate(overflowingAnchor))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void semanticOutputIsDeterministicAcrossLocaleTimezoneAndIteration() {
        Locale originalLocale = Locale.getDefault();
        TimeZone originalTimeZone = TimeZone.getDefault();
        DistanceEnvelopeInput input = submittedInput(12_345L, 2, 3, 12_000L);
        DistanceEnvelopeResult expected = calculator.calculate(input);
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"));
            for (int iteration = 0; iteration < 100; iteration++) {
                assertThat(calculator.calculate(input)).isEqualTo(expected);
            }
        } finally {
            Locale.setDefault(originalLocale);
            TimeZone.setDefault(originalTimeZone);
        }
    }

    @Test
    void resultRecordRejectsContradictoryShapes() {
        assertThatThrownBy(() -> new DistanceEnvelopeResult(
                DistanceEnvelopeResult.POLICY_VERSION,
                ENVELOPE,
                NOT_APPLICABLE,
                DistanceEnvelopeResult.Metric.DISTANCE,
                DistanceEnvelopeResult.Unit.METRES,
                DistanceEnvelopeResult.Operator.GTE,
                100L,
                5_000L,
                5_500L,
                null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DistanceEnvelopeResult(
                DistanceEnvelopeResult.POLICY_VERSION,
                REPORT_ONLY,
                NOT_APPLICABLE,
                DistanceEnvelopeResult.Metric.DISTANCE,
                DistanceEnvelopeResult.Unit.METRES,
                DistanceEnvelopeResult.Operator.GTE,
                100L,
                null,
                null,
                null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DistanceEnvelopeResult.envelope(
                MAINTAIN_ONLY, 5_001L, 5_500L
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void productionPackageHasNoFrameworkPersistenceClockNetworkOrExtraInputs()
            throws IOException {
        List<Path> sources;
        try (Stream<Path> files = Files.list(PRODUCTION_PACKAGE)) {
            sources = files.filter(path -> path.toString().endsWith(".java")).toList();
        }
        assertThat(sources).hasSize(3);
        String combined = "";
        for (Path source : sources) {
            combined += Files.readString(source) + "\n";
        }

        assertThat(combined).doesNotContain(
                "org.springframework",
                "jakarta.persistence",
                "Jdbc",
                "EntityManager",
                "Repository",
                "java.time",
                "Clock",
                "Instant",
                "HttpClient",
                "RestClient",
                "AiModel",
                "OpenAi",
                "UserPreference",
                "profileGoal",
                "fitnessLevel",
                "heartRate",
                "avgPace",
                "reflectionNote",
                "prompt",
                "double ",
                "float ",
                "BigDecimal"
        );
    }

    private DistanceEnvelopeInput inputFrom(JsonNode input) {
        DistanceEnvelopeInput.ReflectionTerminal terminal =
                DistanceEnvelopeInput.ReflectionTerminal.valueOf(
                        input.path("reflection_terminal").asText()
                );
        return new DistanceEnvelopeInput(
                DistanceEnvelopeInput.DistanceOutcome.valueOf(
                        input.path("distance_outcome").asText()
                ),
                nullableLong(input.get("current_distance_m")),
                terminal,
                nullableEffort(input.get("perceived_effort")),
                nullableSatisfaction(input.get("satisfaction")),
                nullableLong(input.get("prior_30d_max_distance_m"))
        );
    }

    private void assertExpected(
            String caseId,
            DistanceEnvelopeResult actual,
            JsonNode expected
    ) {
        assertThat(actual.policyVersion()).as(caseId)
                .isEqualTo(expected.path("policy_version").asText());
        assertThat(actual.decisionKind().name()).as(caseId)
                .isEqualTo(expected.path("decision_kind").asText());
        assertThat(actual.direction().name()).as(caseId)
                .isEqualTo(expected.path("direction").asText());
        assertThat(actual.metric().name()).as(caseId)
                .isEqualTo(expected.path("metric").asText());
        assertThat(actual.unit().name()).as(caseId)
                .isEqualTo(expected.path("unit").asText());
        assertThat(actual.operator().name()).as(caseId)
                .isEqualTo(expected.path("operator").asText());
        assertThat(actual.targetGridMetres()).as(caseId)
                .isEqualTo(expected.path("target_grid_m").asLong());
        assertThat(actual.inclusiveLowerBoundMetres()).as(caseId)
                .isEqualTo(nullableLong(expected.get("lower_bound_m")));
        assertThat(actual.inclusiveUpperBoundMetres()).as(caseId)
                .isEqualTo(nullableLong(expected.get("upper_bound_m")));
        String reason = expected.path("no_proposal_reason").isNull()
                ? null : expected.path("no_proposal_reason").asText();
        assertThat(actual.noProposalReason() == null
                ? null : actual.noProposalReason().name()).as(caseId).isEqualTo(reason);
    }

    private DistanceEnvelopeResult.Direction expectedDirection(
            DistanceEnvelopeInput.PerceivedEffort effort,
            DistanceEnvelopeInput.Satisfaction satisfaction
    ) {
        if (effort.code() >= 4
                || satisfaction == DistanceEnvelopeInput.Satisfaction.DISSATISFIED) {
            return REDUCE_OR_MAINTAIN;
        }
        if (effort.code() <= 2
                && satisfaction == DistanceEnvelopeInput.Satisfaction.SATISFIED) {
            return INCREASE_ALLOWED;
        }
        return MAINTAIN_ONLY;
    }

    private void assertBoundsForDirection(
            DistanceEnvelopeResult result,
            DistanceEnvelopeResult.Direction direction
    ) {
        switch (direction) {
            case INCREASE_ALLOWED -> assertEnvelope(
                    result, direction, 5_000L, 5_500L
            );
            case REDUCE_OR_MAINTAIN -> assertEnvelope(
                    result, direction, 4_500L, 5_000L
            );
            case MAINTAIN_ONLY -> assertEnvelope(
                    result, direction, 5_000L, 5_000L
            );
            case NOT_APPLICABLE -> throw new AssertionError(
                    "submitted reflection must select an envelope direction"
            );
        }
    }

    private DistanceEnvelopeResult calculate(
            long current,
            DistanceEnvelopeInput.ReflectionTerminal terminal,
            Integer effort,
            Integer satisfaction,
            Long anchor
    ) {
        if (terminal == SUBMITTED) {
            return calculator.calculate(submittedInput(current, effort, satisfaction, anchor));
        }
        return calculator.calculate(new DistanceEnvelopeInput(
                AVAILABLE, current, terminal, null, null, anchor
        ));
    }

    private DistanceEnvelopeInput submittedInput(
            long current,
            int effort,
            int satisfaction,
            Long anchor
    ) {
        return new DistanceEnvelopeInput(
                AVAILABLE,
                current,
                SUBMITTED,
                DistanceEnvelopeInput.PerceivedEffort.fromCode(effort),
                DistanceEnvelopeInput.Satisfaction.fromCode(satisfaction),
                anchor
        );
    }

    private void assertEnvelope(
            DistanceEnvelopeResult result,
            DistanceEnvelopeResult.Direction direction,
            long lower,
            long upper
    ) {
        assertThat(result.decisionKind()).isEqualTo(ENVELOPE);
        assertThat(result.direction()).isEqualTo(direction);
        assertThat(result.inclusiveLowerBoundMetres()).isEqualTo(lower);
        assertThat(result.inclusiveUpperBoundMetres()).isEqualTo(upper);
        assertThat(result.noProposalReason()).isNull();
    }

    private void assertReportOnly(
            DistanceEnvelopeResult result,
            DistanceEnvelopeResult.NoProposalReason reason
    ) {
        assertThat(result.decisionKind()).isEqualTo(REPORT_ONLY);
        assertThat(result.direction()).isEqualTo(NOT_APPLICABLE);
        assertThat(result.inclusiveLowerBoundMetres()).isNull();
        assertThat(result.inclusiveUpperBoundMetres()).isNull();
        assertThat(result.noProposalReason()).isEqualTo(reason);
    }

    private Long nullableLong(JsonNode value) {
        return value == null || value.isNull() ? null : value.asLong();
    }

    private DistanceEnvelopeInput.PerceivedEffort nullableEffort(JsonNode value) {
        return value == null || value.isNull()
                ? null : DistanceEnvelopeInput.PerceivedEffort.fromCode(value.asInt());
    }

    private DistanceEnvelopeInput.Satisfaction nullableSatisfaction(JsonNode value) {
        return value == null || value.isNull()
                ? null : DistanceEnvelopeInput.Satisfaction.fromCode(value.asInt());
    }
}
