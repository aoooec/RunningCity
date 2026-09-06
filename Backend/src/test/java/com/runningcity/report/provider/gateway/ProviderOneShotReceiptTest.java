package com.runningcity.report.provider.gateway;

import com.runningcity.report.provider.ProviderFailure;
import com.runningcity.report.provider.ProviderFailureCode;
import com.runningcity.report.provider.ProviderValidationDetailCode;
import com.runningcity.report.provider.RetryAfterObservation;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProviderOneShotReceiptTest {
    @Test
    void receiptContainsOnlyAllowlistedNeutralMetadata() {
        String receipt = ProviderOneShotReceipt.success(
                "2", "RUN_COACHING_PROMPT_V2",
                new ProviderResponseMetadata("model", null, 11L, 7L, 18L, 120L),
                1
        ).toString();

        assertFalse(receipt.contains("private-api-key"));
        assertFalse(receipt.contains("Authorization"));
        assertFalse(receipt.contains("RUN_COACHING_PROVIDER_REQUEST"));
        assertFalse(receipt.contains("안정적으로 이어가세요"));
    }

    @Test
    void receiptRejectsMoreThanOneProviderCall() {
        assertThrows(IllegalArgumentException.class, () ->
                ProviderOneShotReceipt.failure(
                        "2", "RUN_COACHING_PROMPT_V2", 2, "PROVIDER_TIMEOUT"
                )
        );
    }

    @Test
    void failureReceiptKeepsOnlyStableValidationDetail() {
        String receipt = ProviderOneShotReceipt.failure(
                "2", "RUN_COACHING_PROMPT_V2", 1,
                new ProviderFailure(
                        ProviderFailureCode.VALIDATION_DOMAIN, false,
                        RetryAfterObservation.unavailable(),
                        ProviderValidationDetailCode.TARGET_RANGE
                )
        ).toString();

        assertFalse(receipt.contains("private-provider-body"));
        org.assertj.core.api.Assertions.assertThat(receipt).contains(
                "stableErrorCode=VALIDATION_DOMAIN",
                "stableValidationDetailCode=TARGET_RANGE"
        );
    }

    @Test
    void oneShotTransportNeverDelegatesASecondRequest() {
        AtomicInteger delegated = new AtomicInteger();
        OneShotProviderTransport transport = new OneShotProviderTransport(call -> {
            delegated.incrementAndGet();
            return new ProviderTransportResult(
                    "{}".getBytes(StandardCharsets.UTF_8),
                    new ProviderResponseMetadata("model", null, null, null, null, 1L)
            );
        });
        ProviderCallSpec call = new ProviderCallSpec(
                "synthetic", new ProviderOutputSchema(
                "schema", com.runningcity.report.coaching.output.RunCoachingOutputV1.ResultKind.REPORT_ONLY,
                "{}"
        ));

        transport.execute(call);
        assertThrows(IllegalStateException.class, () -> transport.execute(call));

        assertEquals(1, delegated.get());
        assertEquals(1, transport.providerCallCount());
    }
}
