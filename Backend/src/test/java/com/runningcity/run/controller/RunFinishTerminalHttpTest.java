package com.runningcity.run.controller;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.exception.BaseException;
import com.runningcity.global.exception.CommonExceptionHandler;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.exception.RunResponseCode;
import com.runningcity.run.service.RunService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RunFinishTerminalHttpTest {
    @Test
    void emptyGpsWithNullableUnmeasuredMetricsIsAccepted() throws Exception {
        RunService service = mock(RunService.class);
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        MockMvc mvc = mvc(service, router);
        when(service.finishSession(anyLong(), anyLong(), any()))
                .thenReturn(RunService.FinishSessionOutcome.FIRST_APPLIED);

        mvc.perform(post("/sessions/11/finish?userId=7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(emptyGpsPayload()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("COMMON_2000"));

        verify(service).finishSession(eq(7L), eq(11L), any(FinishRequest.class));
        verify(router).afterPhoneCompletion(eq(7L), eq(11L), any(FinishRequest.class));
    }

    @Test
    void idempotentRetryReturnsTheExistingStandardSuccessAndSkipsRouter() throws Exception {
        RunService service = mock(RunService.class);
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        MockMvc mvc = mvc(service, router);
        when(service.finishSession(anyLong(), anyLong(), any()))
                .thenReturn(RunService.FinishSessionOutcome.IDEMPOTENT_RETRY);

        mvc.perform(post("/sessions/11/finish?userId=7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(1111)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.code").value("COMMON_2000"));

        verify(router, never()).afterPhoneCompletion(anyLong(), anyLong(), any());
    }

    @Test
    void differentOrLegacyRetryReturnsStableRun4091AndSkipsRouter() throws Exception {
        RunService service = mock(RunService.class);
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        MockMvc mvc = mvc(service, router);
        doThrow(new BaseException(RunResponseCode.SESSION_FINALIZED))
                .when(service).finishSession(anyLong(), anyLong(), any());

        mvc.perform(post("/sessions/11/finish?userId=7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(2222)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("RUN_4091"))
                .andExpect(jsonPath("$.message")
                        .value("해당 세션은 이미 확정되어 업로드할 수 없습니다."));

        verify(router, never()).afterPhoneCompletion(anyLong(), anyLong(), any());
    }

    @Test
    void duplicateCadenceSequenceReturnsStableBadRequestBeforePersistence() throws Exception {
        RunService realValidationService = new RunService(
                mock(com.runningcity.run.repository.RunNativeRepository.class),
                new com.fasterxml.jackson.databind.ObjectMapper(),
                mock(com.runningcity.run.port.RunCompletionJobPort.class)
        );
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        MockMvc mvc = mvc(realValidationService, router);

        mvc.perform(post("/sessions/11/finish?userId=7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(duplicateCadencePayload()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("RUN_4010"));

        verify(router, never()).afterPhoneCompletion(anyLong(), anyLong(), any());
    }

    private MockMvc mvc(RunService service, AiGenerationModeRouter router) {
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        return MockMvcBuilders
                .standaloneSetup(new RunController(service, router, currentUser))
                .setControllerAdvice(new CommonExceptionHandler())
                .build();
    }

    private String payload(double distance) {
        return """
                {
                  "startTime": 1700000000000,
                  "endTime": 1700000060000,
                  "summary": {"totalDistance": %s},
                  "gpsPoints": [
                    {"seq":1,"latitude":37.0,"longitude":127.0,
                     "createdAt":1700000000000}
                  ]
                }
                """.formatted(distance);
    }

    private String duplicateCadencePayload() {
        return """
                {
                  "startTime": 1700000000000,
                  "endTime": 1700000060000,
                  "summary": {},
                  "gpsPoints": [
                    {"seq":1,"latitude":37.0,"longitude":127.0,
                     "createdAt":1700000000000}
                  ],
                  "cadenceRecords": [
                    {"seq":1,"cadence":170,"createdAt":1700000000000},
                    {"seq":1,"cadence":171,"createdAt":1700000001000}
                  ]
                }
                """;
    }

    private String emptyGpsPayload() {
        return """
                {
                  "clientSecretKey": "empty-gps-fixture",
                  "startTime": 1700000000000,
                  "endTime": 1700000060000,
                  "summary": {
                    "totalSteps": null,
                    "totalDistance": null,
                    "totalCalories": null,
                    "avgHeartRate": null,
                    "duration": 60,
                    "avgCadence": null,
                    "avgPace": null,
                    "elevation": null
                  },
                  "gpsPoints": [],
                  "cadenceRecords": [],
                  "heartRateRecords": []
                }
                """;
    }
}
