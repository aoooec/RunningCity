package com.runningcity.run.reflection;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.exception.BaseException;
import com.runningcity.global.exception.CommonExceptionHandler;
import com.runningcity.report.coaching.readiness.CoachingReadinessRequestPort;
import com.runningcity.run.reflection.controller.RunReflectionController;
import com.runningcity.run.reflection.domain.ReflectionState;
import com.runningcity.run.reflection.dto.RunReflectionRequest;
import com.runningcity.run.reflection.dto.RunReflectionResponse;
import com.runningcity.run.reflection.exception.RunReflectionResponseCode;
import com.runningcity.run.reflection.service.RunReflectionService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RunReflectionControllerTest {
    @Test
    void getUsesCurrentUserAndDoesNotExposeAuthorityOrInternalKeys() throws Exception {
        Fixture fixture = fixture();
        when(fixture.service.get(7L, 11L)).thenReturn(response(ReflectionState.WAITING));

        fixture.mvc.perform(get("/v2/sessions/11/reflection?userId=999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sessionId").value(11))
                .andExpect(jsonPath("$.data.state").value("WAITING"))
                .andExpect(jsonPath("$.data.userId").doesNotExist())
                .andExpect(jsonPath("$.data.commandId").doesNotExist())
                .andExpect(jsonPath("$.data.finishPayloadSha256").doesNotExist());

        verify(fixture.currentUser).requireUserId();
        verify(fixture.service).get(7L, 11L);
    }

    @Test
    void putRequiresUuidIdempotencyKeyAndPassesNoUserIdAuthority() throws Exception {
        Fixture fixture = fixture();
        UUID command = UUID.randomUUID();
        when(fixture.service.put(anyLong(), anyLong(), any(), any()))
                .thenReturn(response(ReflectionState.SUBMITTED));

        fixture.mvc.perform(put("/v2/sessions/11/reflection?userId=999")
                        .header("Idempotency-Key", command)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"perceivedEffort":4,"satisfaction":2,"note":"ok"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("SUBMITTED"));

        verify(fixture.service).put(
                7L,
                11L,
                command,
                new RunReflectionRequest(4, 2, "ok")
        );
        verify(fixture.readiness).afterSourceMayBeReady(11L);

        fixture.mvc.perform(put("/v2/sessions/11/reflection")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"perceivedEffort":4,"satisfaction":2}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REFLECTION_4000"));
        fixture.mvc.perform(put("/v2/sessions/11/reflection")
                        .header("Idempotency-Key", "not-a-uuid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"perceivedEffort":4,"satisfaction":2}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REFLECTION_4000"));
    }

    @Test
    void stableDomainErrorsMapTo404409And503() throws Exception {
        Fixture notFound = fixture();
        when(notFound.service.get(7L, 11L)).thenThrow(
                new BaseException(RunReflectionResponseCode.RESOURCE_NOT_FOUND)
        );
        notFound.mvc.perform(get("/v2/sessions/11/reflection"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REFLECTION_4040"));

        Fixture unavailable = fixture();
        when(unavailable.service.get(7L, 11L)).thenThrow(
                new BaseException(RunReflectionResponseCode.STATE_UNAVAILABLE)
        );
        unavailable.mvc.perform(get("/v2/sessions/11/reflection"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("REFLECTION_5030"));

        Fixture conflict = fixture();
        when(conflict.service.skip(7L, 11L)).thenReturn(
                new RunReflectionService.SkipResult(response(ReflectionState.TIMED_OUT), true)
        );
        conflict.mvc.perform(post("/v2/sessions/11/reflection/skip"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFLECTION_4091"));
    }

    @Test
    void validationUsesBadRequestWithoutCallingService() throws Exception {
        Fixture fixture = fixture();
        fixture.mvc.perform(put("/v2/sessions/11/reflection")
                        .header("Idempotency-Key", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"perceivedEffort":6,"satisfaction":0}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_4050"));
    }

    private Fixture fixture() {
        RunReflectionService service = mock(RunReflectionService.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        CoachingReadinessRequestPort readiness = mock(CoachingReadinessRequestPort.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        MockMvc mvc = MockMvcBuilders
                .standaloneSetup(new RunReflectionController(service, currentUser, readiness))
                .setControllerAdvice(new CommonExceptionHandler())
                .build();
        return new Fixture(mvc, service, currentUser, readiness);
    }

    private RunReflectionResponse response(ReflectionState state) {
        Instant now = Instant.parse("2026-09-03T00:00:00Z");
        return new RunReflectionResponse(
                11L,
                state,
                now,
                now.plusSeconds(1800),
                state == ReflectionState.WAITING ? null : now.plusSeconds(10),
                null
        );
    }

    private record Fixture(
            MockMvc mvc,
            RunReflectionService service,
            CurrentUser currentUser,
            CoachingReadinessRequestPort readiness
    ) {
    }
}
