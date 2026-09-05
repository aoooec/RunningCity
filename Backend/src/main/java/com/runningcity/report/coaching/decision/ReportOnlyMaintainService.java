package com.runningcity.report.coaching.decision;

import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.report.coaching.decision.CoachingProposalDecisionRepository.Mission;
import com.runningcity.report.coaching.decision.CoachingProposalDecisionRepository.OwnedProposal;
import com.runningcity.report.coaching.decision.ReportOnlyMaintainRepository.RetainedAction;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class ReportOnlyMaintainService {
    private final CoachingProposalDecisionRepository missions;
    private final ReportOnlyMaintainRepository actions;

    @Transactional
    public ReportOnlyMaintainResponse maintain(long ownerUserId, long sessionId) {
        if (!missions.lockOwner(ownerUserId)) {
            throw new BaseException(CommonResponseCode.NOT_FOUND);
        }
        OwnedProposal result = missions.findOwnedProposalForUpdate(ownerUserId, sessionId)
                .orElseThrow(() -> new BaseException(CommonResponseCode.NOT_FOUND));
        if (!"REPORT_ONLY".equals(result.resultKind())) {
            throw new BaseException(CoachingDecisionResponseCode.DECISION_NOT_ALLOWED);
        }
        if (!result.hasSource()) {
            throw new BaseException(CoachingDecisionResponseCode.MAINTAIN_UNAVAILABLE);
        }
        Optional<RetainedAction> retained = actions.findAction(result.resultJobId());
        if (retained.isPresent()) {
            return response(retained.orElseThrow(), true);
        }

        Mission source = missions.findMission(ownerUserId, result.sourceMissionId())
                .orElseThrow(() -> new BaseException(
                        CoachingDecisionResponseCode.MAINTAIN_UNAVAILABLE
                ));
        if (!source.status().equals(result.sourceStatus())
                || !source.criteria().equals(result.sourceCriteria())) {
            throw new BaseException(CoachingDecisionResponseCode.MAINTAIN_UNAVAILABLE);
        }
        Optional<Mission> active = missions.findActive(ownerUserId);
        long resultingMissionId;
        if ("ACTIVE".equals(result.sourceStatus())) {
            if (active.isEmpty() || active.orElseThrow().missionId() != source.missionId()) {
                throw new BaseException(CoachingDecisionResponseCode.ACTIVE_MISSION_CONFLICT);
            }
            resultingMissionId = source.missionId();
        } else if ("COMPLETED".equals(result.sourceStatus())) {
            if (active.isPresent()) {
                throw new BaseException(CoachingDecisionResponseCode.ACTIVE_MISSION_CONFLICT);
            }
            resultingMissionId = missions.insertReportOnlyMaintainedMission(
                    ownerUserId, sessionId, source.missionId(), source.criteria()
            );
        } else {
            throw new BaseException(CoachingDecisionResponseCode.MAINTAIN_UNAVAILABLE);
        }
        return response(actions.insert(
                result, ownerUserId, sessionId, resultingMissionId
        ), false);
    }

    private ReportOnlyMaintainResponse response(RetainedAction action, boolean noOp) {
        return new ReportOnlyMaintainResponse(
                "MAINTAIN", action.resultingMissionId(),
                missions.missionStatus(action.resultingMissionId()),
                noOp, action.maintainedAt()
        );
    }
}
