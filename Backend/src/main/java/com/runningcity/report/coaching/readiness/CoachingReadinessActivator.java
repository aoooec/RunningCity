package com.runningcity.report.coaching.readiness;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CoachingReadinessActivator {
    private final CoachingReadinessRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<CoachingReadinessSourceSet> activateIfReady(long sessionId) {
        return repository.lockReadySource(sessionId).map(this::insertOrFind);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public CoachingReadinessSourceSet activateClaimed(CoachingReadinessSource source) {
        return insertOrFind(source);
    }

    private CoachingReadinessSourceSet insertOrFind(CoachingReadinessSource source) {
        Optional<CoachingReadinessSourceSet> inserted = repository.insert(source);
        if (inserted.isPresent()) {
            return inserted.orElseThrow();
        }
        CoachingReadinessSourceSet existing = repository.findByIdentity(
                source.sessionId(),
                source.readinessContractVersion()
        ).orElseThrow(() -> new CoachingReadinessActivationException(
                CoachingReadinessActivationException.ErrorCode.CONFLICT_ROW_NOT_VISIBLE
        ));
        if (!source.hasSamePayload(existing)) {
            throw new CoachingReadinessActivationException(
                    CoachingReadinessActivationException.ErrorCode.CONFLICT_PAYLOAD_MISMATCH
            );
        }
        return existing;
    }
}
