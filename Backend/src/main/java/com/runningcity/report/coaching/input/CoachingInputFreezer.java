package com.runningcity.report.coaching.input;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeCalculator;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeInput;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CoachingInputFreezer {
    private final CoachingInputRepository repository;
    private final DistanceEnvelopeCalculator calculator = new DistanceEnvelopeCalculator();

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<Long> freezeIfReady(long sourceSetId) {
        Optional<CoachingInputRepository.CurrentSource> source = repository.lockCurrentSource(sourceSetId);
        if (source.isEmpty()) {
            return Optional.empty();
        }
        return freezeLocked(source.orElseThrow());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Long> freezeLocked(CoachingInputRepository.CurrentSource source) {
        DistanceEnvelopeInput preliminaryInput = envelopeInput(source, null);
        DistanceEnvelopeResult preliminary = calculator.calculate(preliminaryInput);
        RunCoachingInputV1.Anchor anchor = RunCoachingInputV1.Anchor.notApplicable();
        DistanceEnvelopeResult envelope = preliminary;

        if (preliminary.direction() == DistanceEnvelopeResult.Direction.INCREASE_ALLOWED) {
            CoachingInputRepository.AnchorResolution resolution = repository.resolveIncreaseAnchor(source);
            if (!resolution.complete()) {
                return Optional.empty();
            }
            if (resolution.selected() == null) {
                anchor = RunCoachingInputV1.Anchor.noneInWindow();
            } else {
                CoachingInputRepository.AnchorSource selected = resolution.selected();
                anchor = new RunCoachingInputV1.Anchor(
                        RunCoachingInputV1.Anchor.State.SELECTED,
                        selected.sessionId(), selected.runStartedAt(), selected.finishSchemaVersion(),
                        selected.finishSha256(), selected.snapshotId(),
                        selected.snapshotContractVersion(), selected.metres()
                );
            }
            envelope = calculator.calculate(envelopeInput(source, anchor.distanceMetres()));
        }

        RunCoachingInputV1 input = new RunCoachingInputV1(
                source.bindingContractVersion() == null
                        ? RunCoachingInputV1.LEGACY_SCHEMA_VERSION
                        : RunCoachingInputV1.SCHEMA_VERSION,
                source.ownerUserId(), source.sessionId(), source.sourceSetId(), source.runStartedAt(),
                source.finishSchemaVersion(), source.finishSha256(), source.snapshotId(),
                source.snapshotContractVersion(), source.distanceStatus(), source.distanceReason(),
                source.distanceMetres(), source.readinessContractVersion(),
                new RunCoachingInputV1.Reflection(
                        source.terminalReason(), source.terminalAt(), source.reflectionVersionNo(),
                        source.reflectionUpdatedAt(), source.perceivedEffort(), source.satisfaction()
                ),
                anchor,
                envelope,
                source.priorEvaluation()
        );
        RunCoachingInputCanonicalizer.CanonicalInput canonical =
                RunCoachingInputCanonicalizer.canonicalize(input);
        return Optional.of(repository.insertOrFind(input, canonical));
    }

    private DistanceEnvelopeInput envelopeInput(
            CoachingInputRepository.CurrentSource source,
            Long anchorMetres
    ) {
        DistanceEnvelopeInput.ReflectionTerminal terminal =
                DistanceEnvelopeInput.ReflectionTerminal.valueOf(source.terminalReason());
        DistanceEnvelopeInput.PerceivedEffort effort = source.perceivedEffort() == null ? null
                : DistanceEnvelopeInput.PerceivedEffort.fromCode(source.perceivedEffort());
        DistanceEnvelopeInput.Satisfaction satisfaction = source.satisfaction() == null ? null
                : DistanceEnvelopeInput.Satisfaction.fromCode(source.satisfaction());
        return new DistanceEnvelopeInput(
                DistanceEnvelopeInput.DistanceOutcome.valueOf(source.distanceStatus().name()),
                source.distanceMetres(), terminal, effort, satisfaction, anchorMetres
        );
    }
}
