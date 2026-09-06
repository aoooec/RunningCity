package com.runningcity.report.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderFailureContractTest {
    private static final Path FIXTURE = Path.of(
            "..", "docs", "v2", "fixtures", "provider-failure-001.json"
    );
    private final ProviderFailureNormalizer normalizer = new ProviderFailureNormalizer();

    @Test
    void validationDetailIsNullableAllowlistedAndCoarseCodeBound() {
        ProviderFailure domain = new ProviderFailure(
                ProviderFailureCode.VALIDATION_DOMAIN, false,
                RetryAfterObservation.unavailable(),
                ProviderValidationDetailCode.TARGET_GRID
        );
        assertEquals(ProviderValidationDetailCode.TARGET_GRID,
                domain.validationDetailCode());
        assertThrows(IllegalArgumentException.class, () -> new ProviderFailure(
                ProviderFailureCode.VALIDATION_SCHEMA, false,
                RetryAfterObservation.unavailable(),
                ProviderValidationDetailCode.TARGET_GRID
        ));
    }

    @Test
    void checkedInFixturePinsEveryCodeRetryabilityAndSanitizedRetryAfter() throws Exception {
        JsonNode fixture = new ObjectMapper().readTree(FIXTURE.toFile());
        assertEquals(ProviderFailure.CONTRACT_VERSION, fixture.path("contract_version").asText());
        for (JsonNode expected : fixture.path("cases")) {
            ProviderFailure failure = normalizer.normalize(
                    ProviderFailureSignal.valueOf(expected.path("signal").asText()),
                    expected.has("http_status") ? expected.path("http_status").intValue() : null,
                    expected.has("retry_after_header")
                            ? expected.path("retry_after_header").asText() : null
            );
            assertEquals(ProviderFailureCode.valueOf(expected.path("expected_code").asText()),
                    failure.code(), expected.path("name").asText());
            assertEquals(expected.path("retryable").asBoolean(), failure.retryable(),
                    expected.path("name").asText());
            assertEquals(RetryAfterObservation.State.valueOf(expected.path("retry_after").asText()),
                    failure.retryAfter().state(), expected.path("name").asText());
            if (expected.has("retry_after_seconds")) {
                assertEquals(expected.path("retry_after_seconds").longValue(),
                        failure.retryAfter().delaySeconds());
            } else {
                assertNull(failure.retryAfter().delaySeconds());
            }
        }
    }

    @Test
    void fixtureContainsEveryApprovedHttpStatusForAdapterParity() throws Exception {
        JsonNode fixture = new ObjectMapper().readTree(FIXTURE.toFile());
        Set<Integer> statuses = new java.util.HashSet<>();
        for (JsonNode expected : fixture.path("cases")) {
            if (expected.has("http_status")) {
                statuses.add(expected.path("http_status").intValue());
            }
        }
        assertEquals(Set.of(400, 401, 403, 408, 409, 422, 429,
                500, 501, 502, 503, 504, 505, 418), statuses);
    }

    @Test
    void absentStatusAndUnknownSignalFailClosedWithoutRetry() {
        ProviderFailure unknownSignal = normalizer.normalize(null, 503, "42");
        ProviderFailure missingStatus = normalizer.normalize(
                ProviderFailureSignal.HTTP_STATUS, null, "42"
        );
        assertEquals(ProviderFailureCode.UNKNOWN, unknownSignal.code());
        assertEquals(ProviderFailureCode.UNKNOWN, missingStatus.code());
        assertFalse(unknownSignal.retryable());
        assertFalse(missingStatus.retryable());
    }

    @Test
    void retryAfterRetainsOnlyBoundedObservationAndNeverRawHeader() {
        String canary = "provider-header-private-user-918273";
        assertEquals(RetryAfterObservation.State.UNAVAILABLE,
                normalizer.observeRetryAfter(" \t ").state());
        assertEquals(RetryAfterObservation.bounded(0), normalizer.observeRetryAfter("0"));
        assertEquals(RetryAfterObservation.bounded(3_600), normalizer.observeRetryAfter("3600"));
        for (String unusable : new String[]{"-1", "3601", canary, "999999999999999999999"}) {
            ProviderFailure failure = normalizer.normalize(
                    ProviderFailureSignal.HTTP_STATUS, 429, unusable
            );
            assertEquals(RetryAfterObservation.State.AVAILABLE_UNUSABLE,
                    failure.retryAfter().state());
            assertNull(failure.retryAfter().delaySeconds());
            assertFalse(failure.toString().contains(canary));
            assertFalse(failure.code().name().contains(canary));
        }
    }

    @Test
    void classifierIsDeterministicAcrossLocaleTimezoneAndRepeatedCalls() {
        Locale originalLocale = Locale.getDefault();
        TimeZone originalZone = TimeZone.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"));
            ProviderFailure expected = normalizer.normalize(
                    ProviderFailureSignal.HTTP_STATUS, 429, "42"
            );
            for (int index = 0; index < 100; index++) {
                assertEquals(expected, normalizer.normalize(
                        ProviderFailureSignal.HTTP_STATUS, 429, "42"
                ));
            }
        } finally {
            Locale.setDefault(originalLocale);
            TimeZone.setDefault(originalZone);
        }
    }

    @Test
    void productionTaxonomyStaysPureAndDoesNotScheduleOrImportProviderFrameworks()
            throws Exception {
        Path root = Path.of("..");
        Path provider = root.resolve("Backend/src/main/java/com/runningcity/report/provider");
        try (Stream<Path> sources = Files.list(provider)) {
            for (Path source : sources.filter(Files::isRegularFile).toList()) {
                String text = Files.readString(source);
                assertFalse(text.contains("org.springframework") || text.contains("JdbcClient"));
                assertFalse(text.contains("openai") || text.contains("spring.ai"));
                assertFalse(text.contains("Thread.sleep") || text.contains("next_attempt_at"));
                assertFalse(text.contains("prompt") || text.contains("canonicalPayload"));
            }
        }
        assertTrue(Files.readString(root.resolve(
                "Backend/src/main/java/com/runningcity/report/job/port/AiModelFailure.java"
        )).contains("PROVIDER_TIMEOUT"));
    }
}
