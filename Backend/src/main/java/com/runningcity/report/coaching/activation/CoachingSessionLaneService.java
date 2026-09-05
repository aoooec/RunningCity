package com.runningcity.report.coaching.activation;

import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CoachingSessionLaneService {
    private final CoachingSessionLaneRepository repository;

    public CoachingSessionLaneService(CoachingSessionLaneRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public CoachingSessionLaneRepository.GenerationLane requireOwnedFinalized(
            long ownerUserId,
            long sessionId
    ) {
        return repository.findOwnedFinalized(ownerUserId, sessionId)
                .orElseThrow(() -> new BaseException(CommonResponseCode.NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public boolean isCoaching(long sessionId) {
        return repository.isCoaching(sessionId);
    }

    public void rejectLegacyGenerationForCoaching(
            CoachingSessionLaneRepository.GenerationLane lane
    ) {
        if (lane == CoachingSessionLaneRepository.GenerationLane.COACHING_V1) {
            throw new BaseException(
                    CoachingActivationResponseCode.LEGACY_GENERATION_DISABLED
            );
        }
    }
}
