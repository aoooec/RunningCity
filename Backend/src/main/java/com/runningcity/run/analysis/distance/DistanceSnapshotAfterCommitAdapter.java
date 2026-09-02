package com.runningcity.run.analysis.distance;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class DistanceSnapshotAfterCommitAdapter implements DistanceSnapshotRequestPort {

    private final DistanceSnapshotMaterializer materializer;

    @Override
    public void afterFirstAppliedPhoneFinish(long sessionId) {
        try {
            materializer.materialize(sessionId);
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
