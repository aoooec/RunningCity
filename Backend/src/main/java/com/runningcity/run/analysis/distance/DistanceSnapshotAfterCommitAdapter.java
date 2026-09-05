package com.runningcity.run.analysis.distance;

import com.runningcity.report.coaching.readiness.CoachingReadinessRequestPort;
import com.runningcity.report.coaching.evaluation.MissionEvaluationRequestPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class DistanceSnapshotAfterCommitAdapter implements DistanceSnapshotRequestPort {

    private final DistanceSnapshotMaterializer materializer;
    private final MissionEvaluationRequestPort missionEvaluationRequestPort;
    private final CoachingReadinessRequestPort coachingReadinessRequestPort;

    @Autowired
    public DistanceSnapshotAfterCommitAdapter(
            DistanceSnapshotMaterializer materializer,
            MissionEvaluationRequestPort missionEvaluationRequestPort,
            CoachingReadinessRequestPort coachingReadinessRequestPort
    ) {
        this.materializer = materializer;
        this.missionEvaluationRequestPort = missionEvaluationRequestPort;
        this.coachingReadinessRequestPort = coachingReadinessRequestPort;
    }

    public DistanceSnapshotAfterCommitAdapter(DistanceSnapshotMaterializer materializer) {
        this(materializer, ignored -> { }, ignored -> { });
    }

    @Override
    public void afterFirstAppliedPhoneFinish(long sessionId) {
        try {
            if (materializer.materialize(sessionId).isEmpty()) return;
        } catch (DistanceSnapshotMaterializationException exception) {
            log.error(
                    "event=distance_snapshot_materialization_failed errorCode={}",
                    exception.getErrorCode()
            );
            return;
        } catch (RuntimeException exception) {
            log.error(
                    "event=distance_snapshot_materialization_failed errorCode=MATERIALIZATION_FAILED"
            );
            return;
        }
        try {
            missionEvaluationRequestPort.afterDistanceSnapshotReady(sessionId);
        } catch (RuntimeException exception) {
            log.error("event=mission_evaluation_failed errorCode=EVALUATION_FAILED");
            return;
        }
        coachingReadinessRequestPort.afterSourceMayBeReady(sessionId);
    }
}
