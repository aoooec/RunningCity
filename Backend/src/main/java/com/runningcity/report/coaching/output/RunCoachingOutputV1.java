package com.runningcity.report.coaching.output;

import java.util.List;
import java.util.Objects;

public record RunCoachingOutputV1(
        String outputKind,
        int schemaVersion,
        ResultKind resultKind,
        Report report,
        Proposal proposal
) {
    public static final String OUTPUT_KIND = "RUN_COACHING_RESULT";
    public static final int SCHEMA_VERSION = 1;

    public RunCoachingOutputV1 {
        if (!OUTPUT_KIND.equals(outputKind) || schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("unsupported coaching output contract");
        }
        Objects.requireNonNull(resultKind, "resultKind");
        Objects.requireNonNull(report, "report");
        if ((resultKind == ResultKind.PROPOSAL) != (proposal != null)) {
            throw new IllegalArgumentException("proposal result kind shape mismatch");
        }
    }

    public enum ResultKind {
        PROPOSAL, REPORT_ONLY
    }

    public enum EvidenceRef {
        CURRENT_DISTANCE_OUTCOME,
        TERMINAL_REFLECTION,
        PRIOR_DISTANCE_ANCHOR,
        PRIOR_MISSION_EVALUATION
    }

    public record Report(String text, List<EvidenceRef> evidenceRefs) {
        public Report {
            Objects.requireNonNull(text, "text");
            evidenceRefs = immutableEvidence(evidenceRefs);
        }
    }

    public record Proposal(
            String metric,
            String operator,
            String unit,
            long targetMetres,
            String reason,
            List<EvidenceRef> evidenceRefs
    ) {
        public Proposal {
            Objects.requireNonNull(metric, "metric");
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(unit, "unit");
            Objects.requireNonNull(reason, "reason");
            evidenceRefs = immutableEvidence(evidenceRefs);
        }
    }

    private static List<EvidenceRef> immutableEvidence(List<EvidenceRef> values) {
        return List.copyOf(Objects.requireNonNull(values, "evidenceRefs"));
    }
}
