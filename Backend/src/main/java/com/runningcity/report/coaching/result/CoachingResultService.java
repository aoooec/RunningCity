package com.runningcity.report.coaching.result;

import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CoachingResultService {
    private final CoachingResultRepository repository;

    @Transactional(readOnly = true)
    public CoachingResultResponse get(long ownerUserId, long sessionId) {
        return repository.findOwned(ownerUserId, sessionId)
                .orElseThrow(() -> new BaseException(CommonResponseCode.NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public List<UnseenCoachingResultResponse> unseen(long ownerUserId) {
        return repository.findUnseen(ownerUserId);
    }
}
