package com.runningcity.report.provider.gateway;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.input.RunCoachingInputV1;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public final class ProviderOutputSchemaSelector {
    public static final String CONTRACT_VERSION = "RCV2-PROVIDER-SCHEMA-PROJECTION-001";
    public static final String PROPOSAL_NAME = "run_coaching_proposal_v1";
    public static final String REPORT_ONLY_NAME = "run_coaching_report_only_v1";

    private static final ProviderOutputSchema PROPOSAL = new ProviderOutputSchema(
            PROPOSAL_NAME,
            RunCoachingOutputV1.ResultKind.PROPOSAL,
            readResource("/provider/run-coaching-proposal-001.schema.json")
    );
    private static final ProviderOutputSchema REPORT_ONLY = new ProviderOutputSchema(
            REPORT_ONLY_NAME,
            RunCoachingOutputV1.ResultKind.REPORT_ONLY,
            readResource("/provider/run-coaching-report-only-001.schema.json")
    );

    public ProviderOutputSchema select(RunCoachingInputV1 input) {
        Objects.requireNonNull(input, "input");
        return input.envelope().decisionKind() == DistanceEnvelopeResult.DecisionKind.ENVELOPE
                ? PROPOSAL : REPORT_ONLY;
    }

    private static String readResource(String path) {
        try (InputStream input = ProviderOutputSchemaSelector.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IllegalStateException("provider schema resource unavailable");
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new IllegalStateException("provider schema resource unavailable");
        }
    }
}
