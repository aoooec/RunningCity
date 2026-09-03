package com.runningcity.report.coaching.output;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.runningcity.report.coaching.output.CoachingOutputValidationException.ErrorCode;

public final class StrictCoachingOutputParser {
    public static final int MAX_RESPONSE_BYTES = 8 * 1024;
    private static final Set<String> PROPOSAL_TOP_LEVEL = Set.of(
            "output_kind", "schema_version", "result_kind", "report", "proposal"
    );
    private static final Set<String> REPORT_ONLY_TOP_LEVEL = Set.of(
            "output_kind", "schema_version", "result_kind", "report"
    );
    private static final Set<String> REPORT_FIELDS = Set.of("text", "evidence_refs");
    private static final Set<String> PROPOSAL_FIELDS = Set.of(
            "metric", "operator", "unit", "target_metres", "reason", "evidence_refs"
    );

    private final JsonMapper mapper;

    public StrictCoachingOutputParser() {
        JsonFactory factory = JsonFactory.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .build();
        mapper = JsonMapper.builder(factory).build();
    }

    public RunCoachingOutputV1 parse(byte[] rawUtf8) {
        if (rawUtf8 == null || rawUtf8.length == 0) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_BLANK);
        }
        if (rawUtf8.length > MAX_RESPONSE_BYTES) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_TOO_LARGE);
        }
        if (hasBom(rawUtf8)) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_BOM);
        }
        String decoded = strictUtf8(rawUtf8);
        if (decoded.isBlank()) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_BLANK);
        }
        JsonNode root = readExactlyOneValue(rawUtf8);
        return parseRoot(root);
    }

    private JsonNode readExactlyOneValue(byte[] rawUtf8) {
        try (JsonParser parser = mapper.getFactory().createParser(rawUtf8)) {
            if (parser.nextToken() == null) {
                throw failure(ErrorCode.VALIDATION_RESPONSE_BLANK);
            }
            JsonNode root = mapper.readTree(parser);
            if (parser.nextToken() != null) {
                throw failure(ErrorCode.VALIDATION_RESPONSE_TRAILING_TOKEN);
            }
            return root;
        } catch (CoachingOutputValidationException failure) {
            throw failure;
        } catch (IOException failure) {
            String message = failure.getMessage();
            if (message != null && message.contains("Duplicate field")) {
                throw failure(ErrorCode.VALIDATION_RESPONSE_DUPLICATE_KEY);
            }
            throw failure(ErrorCode.VALIDATION_RESPONSE_MALFORMED_JSON);
        }
    }

    private RunCoachingOutputV1 parseRoot(JsonNode root) {
        requireObject(root);
        String resultKindText = requireText(root, "result_kind");
        RunCoachingOutputV1.ResultKind resultKind = enumValue(
                RunCoachingOutputV1.ResultKind.class, resultKindText
        );
        requireExactFields(root, resultKind == RunCoachingOutputV1.ResultKind.PROPOSAL
                ? PROPOSAL_TOP_LEVEL : REPORT_ONLY_TOP_LEVEL);
        String outputKind = requireText(root, "output_kind");
        int schemaVersion = requireInt(root, "schema_version");
        RunCoachingOutputV1.Report report = parseReport(requireField(root, "report"));
        RunCoachingOutputV1.Proposal proposal = resultKind == RunCoachingOutputV1.ResultKind.PROPOSAL
                ? parseProposal(requireField(root, "proposal")) : null;
        try {
            return new RunCoachingOutputV1(outputKind, schemaVersion, resultKind, report, proposal);
        } catch (IllegalArgumentException failure) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_SHAPE);
        }
    }

    private RunCoachingOutputV1.Report parseReport(JsonNode node) {
        requireObject(node);
        requireExactFields(node, REPORT_FIELDS);
        return new RunCoachingOutputV1.Report(
                requireText(node, "text"), parseEvidence(requireField(node, "evidence_refs"))
        );
    }

    private RunCoachingOutputV1.Proposal parseProposal(JsonNode node) {
        requireObject(node);
        requireExactFields(node, PROPOSAL_FIELDS);
        return new RunCoachingOutputV1.Proposal(
                requireText(node, "metric"), requireText(node, "operator"),
                requireText(node, "unit"), requireLong(node, "target_metres"),
                requireText(node, "reason"), parseEvidence(requireField(node, "evidence_refs"))
        );
    }

    private List<RunCoachingOutputV1.EvidenceRef> parseEvidence(JsonNode node) {
        if (!node.isArray()) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_SHAPE);
        }
        List<RunCoachingOutputV1.EvidenceRef> values = new ArrayList<>();
        Set<RunCoachingOutputV1.EvidenceRef> unique = new HashSet<>();
        for (JsonNode value : node) {
            if (!value.isTextual()) {
                throw failure(ErrorCode.VALIDATION_RESPONSE_SHAPE);
            }
            RunCoachingOutputV1.EvidenceRef parsed = enumValue(
                    RunCoachingOutputV1.EvidenceRef.class, value.textValue()
            );
            if (!unique.add(parsed)) {
                throw failure(ErrorCode.VALIDATION_RESPONSE_SHAPE);
            }
            values.add(parsed);
        }
        return values;
    }

    private void requireObject(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_SHAPE);
        }
    }

    private void requireExactFields(JsonNode node, Set<String> expected) {
        Set<String> actual = new HashSet<>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!actual.equals(expected)) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_SHAPE);
        }
    }

    private JsonNode requireField(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_SHAPE);
        }
        return value;
    }

    private String requireText(JsonNode node, String field) {
        JsonNode value = requireField(node, field);
        if (!value.isTextual()) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_SHAPE);
        }
        return value.textValue();
    }

    private int requireInt(JsonNode node, String field) {
        JsonNode value = requireField(node, field);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_SHAPE);
        }
        return value.intValue();
    }

    private long requireLong(JsonNode node, String field) {
        JsonNode value = requireField(node, field);
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_SHAPE);
        }
        return value.longValue();
    }

    private <T extends Enum<T>> T enumValue(Class<T> type, String value) {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException failure) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_SHAPE);
        }
    }

    private String strictUtf8(byte[] rawUtf8) {
        try {
            CharBuffer decoded = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(rawUtf8));
            return decoded.toString();
        } catch (CharacterCodingException failure) {
            throw failure(ErrorCode.VALIDATION_RESPONSE_UTF8);
        }
    }

    private boolean hasBom(byte[] value) {
        return value.length >= 3 && value[0] == (byte) 0xEF
                && value[1] == (byte) 0xBB && value[2] == (byte) 0xBF;
    }

    private CoachingOutputValidationException failure(ErrorCode code) {
        return new CoachingOutputValidationException(code);
    }
}
