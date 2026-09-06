package com.runningcity.report.provider.gateway;

import com.runningcity.report.coaching.input.RunCoachingInputV1;
import com.runningcity.report.coaching.output.CoachingOutputDomainValidator;
import com.runningcity.report.coaching.output.CoachingOutputValidationException;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;
import com.runningcity.report.coaching.output.StrictCoachingOutputParser;
import com.runningcity.report.coaching.output.ValidatedCoachingOutputV1;
import com.runningcity.report.provider.ProviderFailureNormalizer;
import com.runningcity.report.provider.ProviderFailureSignal;
import com.runningcity.report.provider.ProviderValidationDetailCode;

import java.util.Objects;

public final class ProviderCoachingGateway {
    private final ProviderTransport transport;
    private final ProviderOutputSchemaSelector schemaSelector;
    private final StrictCoachingOutputParser parser;
    private final CoachingOutputDomainValidator validator;
    private final ProviderFailureNormalizer failureNormalizer;

    public ProviderCoachingGateway(ProviderTransport transport) {
        this(
                transport,
                new ProviderOutputSchemaSelector(),
                new StrictCoachingOutputParser(),
                new CoachingOutputDomainValidator(),
                new ProviderFailureNormalizer()
        );
    }

    ProviderCoachingGateway(
            ProviderTransport transport,
            ProviderOutputSchemaSelector schemaSelector,
            StrictCoachingOutputParser parser,
            CoachingOutputDomainValidator validator,
            ProviderFailureNormalizer failureNormalizer
    ) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.schemaSelector = Objects.requireNonNull(schemaSelector, "schemaSelector");
        this.parser = Objects.requireNonNull(parser, "parser");
        this.validator = Objects.requireNonNull(validator, "validator");
        this.failureNormalizer = Objects.requireNonNull(failureNormalizer, "failureNormalizer");
    }

    public ProviderCoachingResult generate(RunCoachingInputV1 input, String prompt) {
        Objects.requireNonNull(input, "input");
        ProviderCallSpec call = new ProviderCallSpec(prompt, schemaSelector.select(input));
        ProviderTransportResult transportResult = execute(call);
        try {
            RunCoachingOutputV1 parsed = parser.parse(transportResult.outputUtf8());
            ValidatedCoachingOutputV1 validated = validator.validate(input, parsed);
            return new ProviderCoachingResult(validated, transportResult.metadata());
        } catch (CoachingOutputValidationException failure) {
            throw stableValidationFailure(failure.errorCode());
        }
    }

    private ProviderTransportResult execute(ProviderCallSpec call) {
        try {
            ProviderTransportResult result = transport.execute(call);
            if (result == null) {
                throw stableFailure(ProviderFailureSignal.ADAPTER_INTERNAL);
            }
            return result;
        } catch (ProviderCallException stable) {
            throw stable;
        } catch (RuntimeException unexpected) {
            throw stableFailure(ProviderFailureSignal.ADAPTER_INTERNAL);
        }
    }

    private ProviderFailureSignal validationSignal(
            CoachingOutputValidationException.ErrorCode code
    ) {
        if (code == CoachingOutputValidationException.ErrorCode.VALIDATION_RESPONSE_BLANK) {
            return ProviderFailureSignal.CONTENT_MISSING;
        }
        return code.name().startsWith("VALIDATION_RESPONSE_")
                ? ProviderFailureSignal.VALIDATION_SCHEMA
                : ProviderFailureSignal.VALIDATION_DOMAIN;
    }

    private ProviderCallException stableFailure(ProviderFailureSignal signal) {
        return new ProviderCallException(failureNormalizer.normalize(signal, null, null));
    }

    private ProviderCallException stableValidationFailure(
            CoachingOutputValidationException.ErrorCode code
    ) {
        return new ProviderCallException(
                failureNormalizer.normalize(validationSignal(code), null, null)
                        .withValidationDetail(validationDetail(code))
        );
    }

    static ProviderValidationDetailCode validationDetail(
            CoachingOutputValidationException.ErrorCode code
    ) {
        return switch (code) {
            case VALIDATION_RESPONSE_TOO_LARGE -> ProviderValidationDetailCode.RESPONSE_TOO_LARGE;
            case VALIDATION_RESPONSE_BOM -> ProviderValidationDetailCode.RESPONSE_BOM;
            case VALIDATION_RESPONSE_UTF8 -> ProviderValidationDetailCode.RESPONSE_UTF8;
            case VALIDATION_RESPONSE_BLANK -> ProviderValidationDetailCode.RESPONSE_BLANK;
            case VALIDATION_RESPONSE_MALFORMED_JSON -> ProviderValidationDetailCode.RESPONSE_MALFORMED_JSON;
            case VALIDATION_RESPONSE_DUPLICATE_KEY -> ProviderValidationDetailCode.RESPONSE_DUPLICATE_KEY;
            case VALIDATION_RESPONSE_TRAILING_TOKEN -> ProviderValidationDetailCode.RESPONSE_TRAILING_TOKEN;
            case VALIDATION_RESPONSE_SHAPE -> ProviderValidationDetailCode.RESPONSE_SHAPE;
            case VALIDATION_OUTPUT_BRANCH -> ProviderValidationDetailCode.OUTPUT_BRANCH;
            case VALIDATION_OUTPUT_TEXT -> ProviderValidationDetailCode.OUTPUT_TEXT;
            case VALIDATION_OUTPUT_EVIDENCE -> ProviderValidationDetailCode.OUTPUT_EVIDENCE;
            case VALIDATION_OUTPUT_PROPOSAL_SHAPE -> ProviderValidationDetailCode.PROPOSAL_SHAPE;
            case VALIDATION_OUTPUT_PROPOSAL_CONSTRAINT -> ProviderValidationDetailCode.PROPOSAL_CONSTRAINT;
            case VALIDATION_OUTPUT_TARGET_RANGE -> ProviderValidationDetailCode.TARGET_RANGE;
            case VALIDATION_OUTPUT_TARGET_GRID -> ProviderValidationDetailCode.TARGET_GRID;
        };
    }
}
