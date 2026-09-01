package com.runningcity.run.controller;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.exception.CommonExceptionHandler;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.run.service.RunService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RunRewardFailClosedHttpTest {
    @Test
    void everyNonNullRewardShapeReturnsStableBadRequestBeforeMutableFlow() throws Exception {
        RunService service = mock(RunService.class);
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        MockMvc mvc = MockMvcBuilders
                .standaloneSetup(new RunController(service, router, currentUser))
                .setControllerAdvice(new CommonExceptionHandler())
                .build();

        for (String rewards : new String[]{"{}", "{\"exp\":0,\"credit\":0}",
                "{\"exp\":800,\"credit\":40}"}) {
            mvc.perform(post("/sessions/11/finish?userId=7")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload(rewards)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.code").value("RUN_4009"))
                    .andExpect(jsonPath("$.message")
                            .value("클라이언트 보상 입력은 허용되지 않습니다."));
        }

        verify(service, never()).finishSession(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any()
        );
        verify(router, never()).afterPhoneCompletion(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any()
        );
    }

    private String payload(String rewards) {
        return """
                {
                  "startTime": 1700000000000,
                  "endTime": 1700000060000,
                  "summary": {},
                  "gpsPoints": [
                    {"seq":1,"latitude":37.0,"longitude":127.0,
                     "createdAt":1700000000000}
                  ],
                  "rewards": %s
                }
                """.formatted(rewards);
    }
}
