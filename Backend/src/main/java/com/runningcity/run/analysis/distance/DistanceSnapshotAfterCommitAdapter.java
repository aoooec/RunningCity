package com.runningcity.run.analysis.distance;

import com.runningcity.report.coaching.readiness.CoachingReadinessRequestPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class DistanceSnapshotAfterCommitAdapter implements DistanceSnapshotRequestPort {

    private final DistanceSnapshotMaterializer materializer;
    private final CoachingReadinessRequestPort coachingReadinessRequestPort;

    @Autowired
    public DistanceSnapshotAfterCommitAdapter(
            DistanceSnapshotMaterializer materializer,
            CoachingReadinessRequestPort coachingReadinessRequestPort
    ) {
        this.materializer = materializer;
        this.coachingReadinessRequestPort = coachingReadinessRequestPort;
    }

    public DistanceSnapshotAfterCommitAdapter(DistanceSnapshotMaterializer materializer) {
        this(materializer, ignored -> { });
    }

    @Override
    public void afterFirstAppliedPhoneFinish(long sessionId) {
        try {
            materializer.materialize(sessionId);
            coachingReadinessRequestPort.afterSourceMayBeReady(sessionId);
        } catch (DistanceSnapshotMaterializationException exception) {
            log.error(
                    "event=distance_snapshot_materialization_failed errorCode={}",
                    exception.getErrorCode()
            );
        } catch (RuntimeException exception) {
            log.error(
                    "event=distance_snapshot_materialization_failed errorCode=MATERIALIZATION_FAILED"
            );
        }
    }
}
