package com.runningcity.report.coaching.evaluation;

import com.runningcity.run.analysis.distance.DistanceFact;

import java.util.Objects;

public record DistanceMissionEvaluation(Outcome outcome, Reason reason) {
    public DistanceMissionEvaluation {
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(reason, "reason");
    }

    public enum Outcome { MET, NOT_MET, UNVERIFIABLE }

    public enum Reason {
        TARGET_REACHED, BELOW_TARGET, DISTANCE_MISSING, DISTANCE_INVALID
    }

    public static DistanceMissionEvaluation evaluate(DistanceFact fact, long targetMetres) {
        Objects.requireNonNull(fact, "fact");
        if (targetMetres <= 0) {
            throw new IllegalArgumentException("target must be positive");
        }
        return switch (fact.status()) {
            case AVAILABLE -> fact.canonicalMetres() >= targetMetres
                    ? new DistanceMissionEvaluation(Outcome.MET, Reason.TARGET_REACHED)
                    : new DistanceMissionEvaluation(Outcome.NOT_MET, Reason.BELOW_TARGET);
            case MISSING -> new DistanceMissionEvaluation(
                    Outcome.UNVERIFIABLE, Reason.DISTANCE_MISSING
            );
            case INVALID -> new DistanceMissionEvaluation(
                    Outcome.UNVERIFIABLE, Reason.DISTANCE_INVALID
            );
        };
    }
}
