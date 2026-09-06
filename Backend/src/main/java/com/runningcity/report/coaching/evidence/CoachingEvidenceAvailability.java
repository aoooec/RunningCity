package com.runningcity.report.coaching.evidence;

import com.runningcity.report.coaching.input.RunCoachingInputV1;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

/** Single deterministic policy for projecting and validating input-specific evidence. */
public final class CoachingEvidenceAvailability {
    private CoachingEvidenceAvailability() {
    }

    public static List<RunCoachingOutputV1.EvidenceRef> availableFor(
            RunCoachingInputV1 input
    ) {
        Objects.requireNonNull(input, "input");
        List<RunCoachingOutputV1.EvidenceRef> values = new ArrayList<>();
        values.add(RunCoachingOutputV1.EvidenceRef.CURRENT_DISTANCE_OUTCOME);
        values.add(RunCoachingOutputV1.EvidenceRef.TERMINAL_REFLECTION);
        if (input.anchor().state() == RunCoachingInputV1.Anchor.State.SELECTED) {
            values.add(RunCoachingOutputV1.EvidenceRef.PRIOR_DISTANCE_ANCHOR);
        }
        if (input.priorEvaluation().state()
                == RunCoachingInputV1.PriorEvaluation.State.EVALUATED) {
            values.add(RunCoachingOutputV1.EvidenceRef.PRIOR_MISSION_EVALUATION);
        }
        return List.copyOf(values);
    }

    public static boolean isValidSelection(
            List<RunCoachingOutputV1.EvidenceRef> selection,
            Collection<RunCoachingOutputV1.EvidenceRef> available
    ) {
        Objects.requireNonNull(available, "available");
        if (selection == null || selection.isEmpty()) {
            return false;
        }
        EnumSet<RunCoachingOutputV1.EvidenceRef> unique = EnumSet.noneOf(
                RunCoachingOutputV1.EvidenceRef.class
        );
        for (RunCoachingOutputV1.EvidenceRef reference : selection) {
            if (reference == null || !unique.add(reference) || !available.contains(reference)) {
                return false;
            }
        }
        return true;
    }
}
