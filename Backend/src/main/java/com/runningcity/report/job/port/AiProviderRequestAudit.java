package com.runningcity.report.job.port;

/** Durable provider-call trace. It deliberately excludes request and response bodies. */
public record AiProviderRequestAudit(
        String schemaVersion,
        String promptVersion,
        String outboundSha256
) {
    public AiProviderRequestAudit {
        if (schemaVersion == null || schemaVersion.isBlank()
                || promptVersion == null || promptVersion.isBlank()
                || outboundSha256 == null || !outboundSha256.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("invalid provider request audit trace");
        }
    }
}
