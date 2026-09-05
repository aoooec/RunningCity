package com.runningcity.report.coaching.evaluation;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class MissionEvaluationReconciler {
    private final MissionEvaluationRepository repository;
    private final MissionEvaluationService service;

    @Transactional
    public ReconciliationOutcome reconcileOne() {
        Optional<MissionEvaluationRepository.Claim> claim = repository.claimNextMissing();
        if (claim.isEmpty()) return ReconciliationOutcome.NO_CANDIDATE;
        MissionEvaluationRepository.Claim selected = claim.orElseThrow();
        service.evaluateClaimed(selected.sessionId(), selected.ownerUserId());
        return ReconciliationOutcome.EVALUATED;
    }

    public enum ReconciliationOutcome { EVALUATED, NO_CANDIDATE }
}
