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
    public static final String SCHEMA_VERSION_2 = "2";
    public static final String PROMPT_VERSION_2 = "RUN_COACHING_PROMPT_V2";
    public static final String PROMPT_VERSION_3 = "RUN_COACHING_PROMPT_V3";
    public static final String PROMPT_VERSION_4 = "RUN_COACHING_PROMPT_V4";
    public static final String PROMPT_VERSION_5 = "RUN_COACHING_PROMPT_V5";

    public CoachingProviderRequestV1 {
        boolean v1 = PROMPT_VERSION.equals(promptVersion) && SCHEMA_VERSION.equals(schemaVersion);
        boolean v2 = PROMPT_VERSION_2.equals(promptVersion)
                && SCHEMA_VERSION_2.equals(schemaVersion);
        boolean v3 = PROMPT_VERSION_3.equals(promptVersion)
                && SCHEMA_VERSION_2.equals(schemaVersion);
        boolean v4 = PROMPT_VERSION_4.equals(promptVersion)
                && SCHEMA_VERSION_2.equals(schemaVersion);
        boolean v5 = PROMPT_VERSION_5.equals(promptVersion)
                && SCHEMA_VERSION_2.equals(schemaVersion);
        if (!v1 && !v2 && !v3 && !v4 && !v5) {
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
