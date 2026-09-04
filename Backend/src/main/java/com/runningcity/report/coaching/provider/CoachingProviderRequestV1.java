package com.runningcity.report.coaching.provider;

import java.util.Objects;

/** Exact outbound bytes are an internal trace only; their digest is never sent to a provider. */
public record CoachingProviderRequestV1(
        String promptVersion,
        String schemaVersion,
        byte[] utf8,
        String sha256
) {
    public static final String REQUEST_KIND = "RUN_COACHING_PROVIDER_REQUEST";
    public static final String SCHEMA_VERSION = "1";
    public static final String PROMPT_VERSION = "RUN_COACHING_PROMPT_V1";

    public CoachingProviderRequestV1 {
        if (!PROMPT_VERSION.equals(promptVersion) || !SCHEMA_VERSION.equals(schemaVersion)) {
            throw new IllegalArgumentException("unsupported coaching provider request contract");
        }
        utf8 = Objects.requireNonNull(utf8, "utf8").clone();
        if (utf8.length == 0 || sha256 == null || !sha256.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("invalid coaching provider request trace");
        }
    }

    @Override
    public byte[] utf8() {
        return utf8.clone();
    }

    @Override
    public String toString() {
        return "CoachingProviderRequestV1[promptVersion=" + promptVersion
                + ", schemaVersion=" + schemaVersion + ", bytes=" + utf8.length + "]";
    }
}
