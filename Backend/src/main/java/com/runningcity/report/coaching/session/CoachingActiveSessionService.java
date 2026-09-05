package com.runningcity.report.coaching.session;

import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.run.exception.RunResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CoachingActiveSessionService {
    private final CoachingActiveSessionRepository repository;

    @Transactional(readOnly = true)
    public CurrentCoachingSessionResponse current(long ownerUserId) {
        return new CurrentCoachingSessionResponse(repository.findOpen(ownerUserId)
                .map(value -> new CurrentCoachingSessionResponse.Session(
                        value.sessionId(), value.openedAt()
                )).orElse(null));
    }

    @Transactional
    public CancelCoachingSessionResponse cancel(long ownerUserId, long sessionId) {
        if (!repository.lockOwner(ownerUserId)) {
            throw notFound();
        }
        CoachingActiveSessionRepository.TerminalCandidate session =
                repository.findOwnedForUpdate(ownerUserId, sessionId)
                        .orElseThrow(this::notFound);
        if (session.cancelledAt() != null) {
            return new CancelCoachingSessionResponse(
                    sessionId, "CANCELLED", session.cancelledAt(), true
            );
        }
        if (session.endTime() != null) {
            throw new BaseException(RunResponseCode.COACHING_SESSION_TERMINAL_CONFLICT);
        }
        return new CancelCoachingSessionResponse(
                sessionId, "CANCELLED", repository.cancel(sessionId), false
        );
    }

    private BaseException notFound() {
        return new BaseException(CommonResponseCode.NOT_FOUND);
    }
}
