package com.runningcity.report.coaching.evaluation;

import com.runningcity.report.coaching.evaluation.MissionEvaluationRepository.Source;
import com.runningcity.report.coaching.evaluation.MissionEvaluationRepository.Stored;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class MissionEvaluationService {
    public static final String EVALUATOR_VERSION = "RCV2-MISSION-EVALUATOR-001";

    private final MissionEvaluationRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<Stored> evaluate(long sessionId) {
        Optional<Long> owner = repository.findSelectedOwner(sessionId);
        if (owner.isEmpty()) return Optional.empty();
        if (!repository.lockOwner(owner.orElseThrow())) return Optional.empty();
        return evaluateLocked(sessionId, owner.orElseThrow());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Stored> evaluateClaimed(long sessionId, long ownerUserId) {
        return evaluateLocked(sessionId, ownerUserId);
    }

    private Optional<Stored> evaluateLocked(long sessionId, long ownerUserId) {
        Optional<Source> maybeSource = repository.findSourceForUpdate(sessionId, ownerUserId);
        if (maybeSource.isEmpty()) return Optional.empty();
        Source source = maybeSource.orElseThrow();
        if (!"DISTANCE".equals(source.metric()) || !"GTE".equals(source.operator())
                || !"METRES".equals(source.unit())) {
            throw new MissionEvaluationException("UNSUPPORTED_CRITERIA");
        }
        DistanceMissionEvaluation result = DistanceMissionEvaluation.evaluate(
                source.fact(), source.targetMetres()
        );
        Optional<Stored> existing = repository.findStored(sessionId, EVALUATOR_VERSION);
        if (existing.isPresent()) {
            Stored retained = existing.orElseThrow();
            if (!retained.sameDeterministicPayload(source, result)) {
                throw new MissionEvaluationException("IMMUTABLE_EVALUATION_CONFLICT");
            }
            return existing;
        }
        boolean completionApplied = result.outcome()
                == DistanceMissionEvaluation.Outcome.MET
                && repository.completeMission(source.missionId(), source.sessionId());
        return Optional.of(repository.insert(
                source, EVALUATOR_VERSION, result, completionApplied
        ));
    }
}
