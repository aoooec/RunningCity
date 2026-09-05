package com.runningcity.report.coaching.decision;

import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.report.coaching.decision.CoachingProposalDecisionRepository.ExistingDecision;
import com.runningcity.report.coaching.decision.CoachingProposalDecisionRepository.Mission;
import com.runningcity.report.coaching.decision.CoachingProposalDecisionRepository.OwnedProposal;
import com.runningcity.report.coaching.mission.CoachingMissionCriteria;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CoachingProposalDecisionService {
    private final CoachingProposalDecisionRepository repository;

    @Transactional
    public CoachingProposalDecisionResponse decide(
            long ownerUserId,
            long sessionId,
            CoachingProposalDecisionRequest request
    ) {
        validateShape(request);
        if (!repository.lockOwner(ownerUserId)) {
            throw notFound();
        }
        OwnedProposal proposal = repository.findOwnedProposalForUpdate(ownerUserId, sessionId)
                .orElseThrow(this::notFound);
        if (!"PROPOSAL".equals(proposal.resultKind()) || proposal.targetMetres() == null) {
            throw proposalUnavailable();
        }
        if (request.type() == CoachingProposalDecisionType.REJECT && proposal.hasSource()) {
            throw new BaseException(CoachingDecisionResponseCode.DECISION_NOT_ALLOWED);
        }

        Optional<ExistingDecision> existing = repository.findDecision(proposal.resultJobId());
        if (existing.isPresent()) {
            ExistingDecision retained = existing.orElseThrow();
            if (retained.type() != request.type()) {
                throw new BaseException(CoachingDecisionResponseCode.DECISION_CONFLICT);
            }
            return response(retained, true);
        }

        Long resultingMissionId = switch (request.type()) {
            case REJECT -> null;
            case MAINTAIN -> maintain(ownerUserId, sessionId, proposal);
            case ACCEPT -> accept(
                    ownerUserId, sessionId, proposal, request.expectedActiveMissionId()
            );
        };
        ExistingDecision inserted = repository.insertDecision(
                proposal, ownerUserId, sessionId, request.type(),
                request.expectedActiveMissionId(), resultingMissionId
        );
        return response(inserted, false);
    }

    private Long maintain(long ownerUserId, long sessionId, OwnedProposal proposal) {
        if (!proposal.hasSource()) {
            throw new BaseException(CoachingDecisionResponseCode.MAINTAIN_UNAVAILABLE);
        }
        Mission source = repository.findMission(ownerUserId, proposal.sourceMissionId())
                .orElseThrow(this::maintainUnavailable);
        if (!sourceMatchesSnapshot(source, proposal)) {
            throw new BaseException(CoachingDecisionResponseCode.MAINTAIN_UNAVAILABLE);
        }
        Optional<Mission> active = repository.findActive(ownerUserId);
        if ("ACTIVE".equals(proposal.sourceStatus())) {
            if (active.isEmpty() || active.orElseThrow().missionId() != source.missionId()) {
                throw new BaseException(CoachingDecisionResponseCode.ACTIVE_MISSION_CONFLICT);
            }
            return source.missionId();
        }
        if (!"COMPLETED".equals(proposal.sourceStatus()) || active.isPresent()) {
            throw new BaseException(CoachingDecisionResponseCode.ACTIVE_MISSION_CONFLICT);
        }
        return repository.insertMission(
                ownerUserId, proposal.resultJobId(), sessionId, source.missionId(),
                CoachingProposalDecisionType.MAINTAIN, source.criteria()
        );
    }

    private Long accept(
            long ownerUserId,
            long sessionId,
            OwnedProposal proposal,
            Long expectedActiveMissionId
    ) {
        Optional<Mission> active = repository.findActive(ownerUserId);
        Long sourceMissionId = proposal.sourceMissionId();
        if (!proposal.hasSource()) {
            if (active.isPresent() || expectedActiveMissionId != null) {
                throw new BaseException(CoachingDecisionResponseCode.ACTIVE_MISSION_CONFLICT);
            }
        } else {
            Mission source = repository.findMission(ownerUserId, sourceMissionId)
                    .orElseThrow(this::activeConflict);
            if (!sourceMatchesSnapshot(source, proposal)) {
                throw new BaseException(CoachingDecisionResponseCode.ACTIVE_MISSION_CONFLICT);
            }
            if ("ACTIVE".equals(proposal.sourceStatus())) {
                if (active.isEmpty()
                        || active.orElseThrow().missionId() != source.missionId()
                        || !Objects.equals(expectedActiveMissionId, source.missionId())) {
                    throw new BaseException(CoachingDecisionResponseCode.ACTIVE_MISSION_CONFLICT);
                }
                repository.replace(source.missionId());
            } else if ("COMPLETED".equals(proposal.sourceStatus())) {
                if (active.isPresent() || expectedActiveMissionId != null) {
                    throw new BaseException(CoachingDecisionResponseCode.ACTIVE_MISSION_CONFLICT);
                }
            } else {
                throw new BaseException(CoachingDecisionResponseCode.ACTIVE_MISSION_CONFLICT);
            }
        }
        CoachingMissionCriteria accepted = CoachingMissionCriteria.distance(proposal.targetMetres());
        return repository.insertMission(
                ownerUserId, proposal.resultJobId(), sessionId, sourceMissionId,
                CoachingProposalDecisionType.ACCEPT, accepted
        );
    }

    private boolean sourceMatchesSnapshot(Mission source, OwnedProposal proposal) {
        return source.status().equals(proposal.sourceStatus())
                && source.criteria().equals(proposal.sourceCriteria());
    }

    private CoachingProposalDecisionResponse response(
            ExistingDecision decision,
            boolean noOp
    ) {
        return new CoachingProposalDecisionResponse(
                decision.type(),
                decision.type() == CoachingProposalDecisionType.ACCEPT
                        ? "ACCEPTED" : "REJECTED",
                decision.resultingMissionId(),
                repository.missionStatus(decision.resultingMissionId()),
                noOp,
                decision.decidedAt()
        );
    }

    private void validateShape(CoachingProposalDecisionRequest request) {
        if (request == null || request.type() == null || request.profileSync() == null
                || request.profileSync() != CoachingProposalDecisionRequest.ProfileSync.NONE
                || (request.type() != CoachingProposalDecisionType.ACCEPT
                    && request.expectedActiveMissionId() != null)
                || (request.expectedActiveMissionId() != null
                    && request.expectedActiveMissionId() <= 0)) {
            throw new BaseException(CoachingDecisionResponseCode.INVALID_COMMAND);
        }
    }

    private BaseException notFound() {
        return new BaseException(CommonResponseCode.NOT_FOUND);
    }

    private BaseException proposalUnavailable() {
        return new BaseException(CoachingDecisionResponseCode.PROPOSAL_UNAVAILABLE);
    }

    private BaseException maintainUnavailable() {
        return new BaseException(CoachingDecisionResponseCode.MAINTAIN_UNAVAILABLE);
    }

    private BaseException activeConflict() {
        return new BaseException(CoachingDecisionResponseCode.ACTIVE_MISSION_CONFLICT);
    }
}
