package com.runningcity.run.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.port.RunCompletionJobPort;
import com.runningcity.run.repository.RunNativeRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RunCompletionIsolationTest {
    @Test
    void completionPortRunsAfterCorePersistence() {
        RunNativeRepository repository = mock(RunNativeRepository.class);
        RunCompletionJobPort port = mock(RunCompletionJobPort.class);
        RunService service = new RunService(repository, new ObjectMapper(), port);
        FinishRequest request = request();
        when(repository.finishUpdateSession(
                anyLong(), anyLong(), any(), any(), isNull(), isNull(), isNull(),
                isNull(), isNull(), isNull(), isNull(), isNull(), eq("[]"),
                eq("[]"), isNull(), anyShort(), anyString()
        )).thenReturn(RunNativeRepository.FinishPersistenceOutcome.FIRST_APPLIED);

        service.finishSession(7L, 11L, request);

        var order = inOrder(repository, port);
        order.verify(repository).finishUpdateSession(
                eq(11L), eq(7L), any(), any(), isNull(), isNull(), isNull(), isNull(),
                isNull(), isNull(), isNull(), isNull(), eq("[]"), eq("[]"),
                isNull(), eq((short) 1), anyString()
        );
        order.verify(port).onFinishedPhoneRun(11L);
    }

    @Test
    void failedCorePersistenceNeverInvokesCompletionPort() {
        RunNativeRepository repository = mock(RunNativeRepository.class);
        RunCompletionJobPort port = mock(RunCompletionJobPort.class);
        RunService service = new RunService(repository, new ObjectMapper(), port);
        org.mockito.Mockito.doThrow(new IllegalStateException("db"))
                .when(repository).finishUpdateSession(
                        anyLong(), anyLong(), any(), any(), isNull(), isNull(), isNull(),
                        isNull(), isNull(), isNull(), isNull(), isNull(), eq("[]"),
                        eq("[]"), isNull(), anyShort(), anyString()
                );

        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class,
                () -> service.finishSession(7L, 11L, request())
        );
        verify(port, never()).onFinishedPhoneRun(anyLong());
    }

    @Test
    void ownerMismatchStopsBeforePointsAndCompletionPort() {
        RunNativeRepository repository = mock(RunNativeRepository.class);
        RunCompletionJobPort port = mock(RunCompletionJobPort.class);
        RunService service = new RunService(repository, new ObjectMapper(), port);
        when(repository.finishUpdateSession(
                anyLong(), anyLong(), any(), any(), isNull(), isNull(), isNull(),
                isNull(), isNull(), isNull(), isNull(), isNull(), eq("[]"), eq("[]"),
                isNull(), anyShort(), anyString()
        )).thenReturn(RunNativeRepository.FinishPersistenceOutcome.NOT_FOUND);

        com.runningcity.global.exception.BaseException failure =
                org.junit.jupiter.api.Assertions.assertThrows(
                        com.runningcity.global.exception.BaseException.class,
                        () -> service.finishSession(8L, 11L, request())
                );

        org.junit.jupiter.api.Assertions.assertEquals(
                com.runningcity.run.exception.RunResponseCode.SESSION_NOT_FOUND,
                failure.getResponseCode()
        );
        verify(repository, never()).batchInsertPoints(anyLong(), any());
        verify(port, never()).onFinishedPhoneRun(anyLong());
    }

    @Test
    void clientRewardsStopBeforeRepositoryAndCompletionPort() {
        RunNativeRepository repository = mock(RunNativeRepository.class);
        RunCompletionJobPort port = mock(RunCompletionJobPort.class);
        RunService service = new RunService(repository, new ObjectMapper(), port);
        FinishRequest request = request();
        request.setRewards(new FinishRequest.Rewards());

        com.runningcity.global.exception.BaseException failure =
                org.junit.jupiter.api.Assertions.assertThrows(
                        com.runningcity.global.exception.BaseException.class,
                        () -> service.finishSession(7L, 11L, request)
                );

        org.junit.jupiter.api.Assertions.assertEquals(
                com.runningcity.run.exception.RunResponseCode.CLIENT_REWARDS_NOT_ALLOWED,
                failure.getResponseCode()
        );
        verify(repository, never()).finishUpdateSession(
                anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), anyShort(), anyString()
        );
        verify(port, never()).onFinishedPhoneRun(anyLong());
    }

    @Test
    void idempotentRetrySkipsEveryDownstreamSideEffect() {
        RunNativeRepository repository = mock(RunNativeRepository.class);
        RunCompletionJobPort port = mock(RunCompletionJobPort.class);
        RunService service = new RunService(repository, new ObjectMapper(), port);
        when(repository.finishUpdateSession(
                anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), anyShort(), anyString()
        )).thenReturn(RunNativeRepository.FinishPersistenceOutcome.IDEMPOTENT_RETRY);

        RunService.FinishSessionOutcome outcome = service.finishSession(7L, 11L, request());

        org.junit.jupiter.api.Assertions.assertEquals(
                RunService.FinishSessionOutcome.IDEMPOTENT_RETRY,
                outcome
        );
        verify(repository, never()).batchInsertPoints(anyLong(), any());
        verify(repository, never()).upsertRouteAndLength(anyLong(), anyDouble());
        verify(port, never()).onFinishedPhoneRun(anyLong());
    }

    @Test
    void conflictSkipsEveryDownstreamSideEffect() {
        RunNativeRepository repository = mock(RunNativeRepository.class);
        RunCompletionJobPort port = mock(RunCompletionJobPort.class);
        RunService service = new RunService(repository, new ObjectMapper(), port);
        when(repository.finishUpdateSession(
                anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), anyShort(), anyString()
        )).thenReturn(RunNativeRepository.FinishPersistenceOutcome.CONFLICT);

        com.runningcity.global.exception.BaseException failure =
                org.junit.jupiter.api.Assertions.assertThrows(
                        com.runningcity.global.exception.BaseException.class,
                        () -> service.finishSession(7L, 11L, request())
                );

        org.junit.jupiter.api.Assertions.assertEquals(
                com.runningcity.run.exception.RunResponseCode.SESSION_FINALIZED,
                failure.getResponseCode()
        );
        verify(repository, never()).batchInsertPoints(anyLong(), any());
        verify(port, never()).onFinishedPhoneRun(anyLong());
    }

    private FinishRequest request() {
        return FinishRequest.builder()
                .startTime(1_700_000_000_000L)
                .endTime(1_700_000_060_000L)
                .summary(FinishRequest.Summary.builder().build())
                .gpsPoints(List.of())
                .cadenceRecords(List.of())
                .heartRateRecords(List.of())
                .build();
    }
}
