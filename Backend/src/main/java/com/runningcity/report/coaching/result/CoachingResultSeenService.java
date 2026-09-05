package com.runningcity.report.coaching.result;

import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CoachingResultSeenService {
    private final CoachingResultSeenRepository repository;
    private final CoachingResultRepository results;

    @Transactional
    public CoachingResultSeenResponse markSeen(long ownerUserId, long sessionId) {
        repository.insertOwned(ownerUserId, sessionId);
        return repository.findOwned(ownerUserId, sessionId).orElseGet(() -> {
            if (!results.existsOwned(ownerUserId, sessionId)) {
                throw new BaseException(CommonResponseCode.NOT_FOUND);
            }
            throw new IllegalStateException("owned coaching result seen receipt unavailable");
        });
    }
}
