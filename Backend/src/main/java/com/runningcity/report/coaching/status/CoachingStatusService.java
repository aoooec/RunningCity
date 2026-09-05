package com.runningcity.report.coaching.status;

import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CoachingStatusService {
    private final CoachingStatusRepository repository;

    public CoachingStatusService(CoachingStatusRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public CoachingStatusResponse get(long ownerUserId, long sessionId) {
        return ownedStatus(ownerUserId, sessionId);
    }

    @Transactional
    public CoachingStatusResponse retry(long ownerUserId, long sessionId) {
        repository.retryOwnedDue(ownerUserId, sessionId);
        return ownedStatus(ownerUserId, sessionId);
    }

    private CoachingStatusResponse ownedStatus(long ownerUserId, long sessionId) {
        return repository.findOwned(ownerUserId, sessionId)
                .orElseThrow(() -> new BaseException(CommonResponseCode.NOT_FOUND));
    }
}
