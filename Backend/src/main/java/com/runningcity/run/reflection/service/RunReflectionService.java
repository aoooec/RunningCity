package com.runningcity.run.reflection.service;

import com.runningcity.global.exception.BaseException;
import com.runningcity.run.ownership.OwnedFinalizedRunAccess;
import com.runningcity.run.reflection.domain.ReflectionState;
import com.runningcity.run.reflection.dto.RunReflectionRequest;
import com.runningcity.run.reflection.dto.RunReflectionResponse;
import com.runningcity.run.reflection.exception.RunReflectionResponseCode;
import com.runningcity.run.reflection.repository.JdbcRunReflectionRepository;
import com.runningcity.run.reflection.repository.JdbcRunReflectionRepository.Lifecycle;
import com.runningcity.run.reflection.repository.JdbcRunReflectionRepository.ReflectionView;
import com.runningcity.run.reflection.repository.JdbcRunReflectionRepository.StoredVersion;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RunReflectionService {
    private static final int NOTE_CODE_POINT_LIMIT = 500;

    private final OwnedFinalizedRunAccess ownedRunAccess;
    private final JdbcRunReflectionRepository repository;

    @Transactional(readOnly = true)
    public RunReflectionResponse get(long authenticatedUserId, long sessionId) {
        ReflectionView view = repository.findOwned(authenticatedUserId, sessionId)
                .orElseThrow(this::notFound);
        requireAvailable(view.lifecycle());
        return response(view);
    }

    @Transactional
    public RunReflectionResponse put(
            long authenticatedUserId,
            long sessionId,
            UUID commandId,
            RunReflectionRequest request
    ) {
        String note = normalizeNote(request.note());
        requireOwnedLock(authenticatedUserId, sessionId);
        Lifecycle lifecycle = mutationLifecycle(sessionId);
        Instant decisionTime = repository.databaseClock();

        StoredVersion existing = repository.findByCommand(
                authenticatedUserId, sessionId, commandId
        ).orElse(null);
        if (existing != null) {
            if (!existing.samePayload(
                    request.perceivedEffort(), request.satisfaction(), note
            )) {
                throw new BaseException(RunReflectionResponseCode.COMMAND_CONFLICT);
            }
            return current(authenticatedUserId, sessionId);
        }

        boolean pending = lifecycle.terminalReason() == null;
        boolean due = !decisionTime.isBefore(lifecycle.deadlineAt());
        if (pending && due) {
            repository.markTimedOut(sessionId, decisionTime);
        }

        int version = repository.nextVersion(authenticatedUserId, sessionId)
                .orElseThrow(this::notFound);
        repository.insertVersion(
                sessionId,
                version,
                commandId,
                request.perceivedEffort(),
                request.satisfaction(),
                note,
                decisionTime
        );
        if (pending && !due) {
            repository.markSubmitted(sessionId, decisionTime);
        }
        return current(authenticatedUserId, sessionId);
    }

    @Transactional
    public SkipResult skip(long authenticatedUserId, long sessionId) {
        requireOwnedLock(authenticatedUserId, sessionId);
        Lifecycle lifecycle = mutationLifecycle(sessionId);
        Instant decisionTime = repository.databaseClock();

        if (lifecycle.terminalReason() == ReflectionState.SKIPPED_BY_USER) {
            return new SkipResult(current(authenticatedUserId, sessionId), false);
        }
        if (lifecycle.terminalReason() != null) {
            return new SkipResult(current(authenticatedUserId, sessionId), true);
        }
        if (!decisionTime.isBefore(lifecycle.deadlineAt())) {
            repository.markTimedOut(sessionId, decisionTime);
            return new SkipResult(current(authenticatedUserId, sessionId), true);
        }

        repository.markSkipped(sessionId, decisionTime);
        return new SkipResult(current(authenticatedUserId, sessionId), false);
    }

    @Transactional
    public TimeoutTransition transitionTimeoutIfDue(long sessionId) {
        Lifecycle lifecycle = repository.lockEligibleFinalized(sessionId).orElse(null);
        if (lifecycle == null || !lifecycle.initialized()) {
            return TimeoutTransition.NOT_AVAILABLE;
        }
        Instant decisionTime = repository.databaseClock();
        if (lifecycle.terminalReason() != null
                || decisionTime.isBefore(lifecycle.deadlineAt())) {
            return TimeoutTransition.NO_OP;
        }
        repository.markTimedOut(sessionId, decisionTime);
        return TimeoutTransition.TIMED_OUT;
    }

    private RunReflectionResponse current(long authenticatedUserId, long sessionId) {
        ReflectionView view = repository.findOwned(authenticatedUserId, sessionId)
                .orElseThrow(this::notFound);
        requireAvailable(view.lifecycle());
        return response(view);
    }

    private void requireOwnedLock(long authenticatedUserId, long sessionId) {
        if (!ownedRunAccess.lockOwnedFinalizedForMutation(authenticatedUserId, sessionId)) {
            throw notFound();
        }
    }

    private Lifecycle mutationLifecycle(long sessionId) {
        Lifecycle lifecycle = repository.findLifecycle(sessionId).orElseThrow(this::notFound);
        if (!lifecycle.eligible()) {
            throw notFound();
        }
        requireAvailable(lifecycle);
        return lifecycle;
    }

    private void requireAvailable(Lifecycle lifecycle) {
        if (!lifecycle.eligible()) {
            throw notFound();
        }
        if (!lifecycle.initialized()) {
            throw new BaseException(RunReflectionResponseCode.STATE_UNAVAILABLE);
        }
    }

    private RunReflectionResponse response(ReflectionView view) {
        Lifecycle lifecycle = view.lifecycle();
        StoredVersion latest = view.latestVersion();
        RunReflectionResponse.ReflectionVersionResponse latestResponse = latest == null
                ? null
                : new RunReflectionResponse.ReflectionVersionResponse(
                        latest.version(),
                        latest.perceivedEffort(),
                        latest.satisfaction(),
                        latest.note(),
                        view.firstSubmittedAt(),
                        latest.updatedAt()
                );
        ReflectionState state = lifecycle.terminalReason() == null
                ? ReflectionState.WAITING
                : lifecycle.terminalReason();
        return new RunReflectionResponse(
                lifecycle.sessionId(),
                state,
                lifecycle.waitStartedAt(),
                lifecycle.deadlineAt(),
                lifecycle.terminalAt(),
                latestResponse
        );
    }

    private String normalizeNote(String note) {
        if (note == null) {
            return null;
        }
        int start = 0;
        int end = note.length();
        while (start < end) {
            int codePoint = note.codePointAt(start);
            if (!isUnicodeWhitespace(codePoint)) {
                break;
            }
            start += Character.charCount(codePoint);
        }
        while (end > start) {
            int codePoint = note.codePointBefore(end);
            if (!isUnicodeWhitespace(codePoint)) {
                break;
            }
            end -= Character.charCount(codePoint);
        }
        String normalized = note.substring(start, end);
        if (normalized.isEmpty()) {
            return null;
        }
        if (normalized.codePointCount(0, normalized.length()) > NOTE_CODE_POINT_LIMIT) {
            throw new BaseException(com.runningcity.global.response.CommonResponseCode.INVALID_INPUT_VALUE);
        }
        return normalized;
    }

    private boolean isUnicodeWhitespace(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint);
    }

    private BaseException notFound() {
        return new BaseException(RunReflectionResponseCode.RESOURCE_NOT_FOUND);
    }

    public record SkipResult(RunReflectionResponse response, boolean conflict) {
    }

    public enum TimeoutTransition {
        TIMED_OUT,
        NO_OP,
        NOT_AVAILABLE
    }
}
