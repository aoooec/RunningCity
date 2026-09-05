package com.runningcity.report.coaching.mission;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CoachingMissionService {
    private final CoachingMissionRepository repository;

    @Transactional(readOnly = true)
    public CoachingMissionStateResponse getActive(long ownerUserId) {
        return new CoachingMissionStateResponse(
                repository.findActive(ownerUserId).orElse(null)
        );
    }
}
