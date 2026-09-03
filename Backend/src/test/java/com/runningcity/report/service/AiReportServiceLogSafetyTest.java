package com.runningcity.report.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.runningcity.global.client.gms.OpenAiClient;
import com.runningcity.onboarding.entity.UserPreference;
import com.runningcity.onboarding.repository.UserPreferenceRepository;
import com.runningcity.report.repository.RunSessionRepository;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.entity.RunSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AiReportServiceLogSafetyTest {
    private static final long USER_CANARY = 918_273_645L;
    private static final long SESSION_CANARY = 817_263_544L;
    private static final String FAILURE_CANARY = "provider-body-reflection-canary";

    private OpenAiClient aiClient;
    private UserPreferenceRepository preferences;
    private RunSessionRepository sessions;
    private AiReportWriteService writer;
    private AiReportService service;

    @BeforeEach
    void setUp() {
        aiClient = mock(OpenAiClient.class);
        preferences = mock(UserPreferenceRepository.class);
        sessions = mock(RunSessionRepository.class);
        writer = mock(AiReportWriteService.class);
        service = new AiReportService(aiClient, preferences, sessions, writer);
    }

    @Test
    void asyncWrapperLogsOnlyStableFailureCode() {
        when(preferences.findByUser_UserId(USER_CANARY))
                .thenThrow(new IllegalStateException(FAILURE_CANARY));

        List<ILoggingEvent> events = capture(() -> service.generateAndSaveAsync(
                USER_CANARY, SESSION_CANARY, finishRequest()
        ));

        assertSingleStableEvent(
                events,
                "event=ai_report_async_failed errorCode=REPORT_GENERATION_FAILED"
        );
        assertNoSensitiveText(events);
    }

    @Test
    void generationProviderFailureLogsOnlyStableCode() {
        stubPreference();
        when(aiClient.chat(anyString(), anyString(), anyString()))
                .thenThrow(new IllegalStateException(FAILURE_CANARY));

        List<ILoggingEvent> events = capture(() -> service.generateAndSave(
                USER_CANARY, SESSION_CANARY, finishRequest()
        ));

        assertSingleStableEvent(
                events,
                "event=ai_report_generation_failed errorCode=PROVIDER_CALL_FAILED"
        );
        assertNoSensitiveText(events);
        verifyNoInteractions(writer);
    }

    @Test
    void generationBlankResponseLogsOnlyStableCode() {
        stubPreference();
        when(aiClient.chat(anyString(), anyString(), anyString())).thenReturn(" ");

        List<ILoggingEvent> events = capture(() -> service.generateAndSave(
                USER_CANARY, SESSION_CANARY, finishRequest()
        ));

        assertSingleStableEvent(
                events,
                "event=ai_report_response_invalid errorCode=BLANK_RESPONSE"
        );
        assertNoSensitiveText(events);
        verifyNoInteractions(writer);
    }

    @Test
    void regenerationProviderFailureLogsOnlyStableCode() {
        RunSession session = session();
        stubPreference();
        when(sessions.findById(SESSION_CANARY)).thenReturn(Optional.of(session));
        when(aiClient.chat(anyString(), anyString(), anyString()))
                .thenThrow(new IllegalStateException(FAILURE_CANARY));

        List<ILoggingEvent> events = capture(() -> assertThat(
                service.generateFromSession(USER_CANARY, SESSION_CANARY)
        ).isNull());

        assertSingleStableEvent(
                events,
                "event=ai_report_regeneration_failed errorCode=PROVIDER_CALL_FAILED"
        );
        assertNoSensitiveText(events);
        verifyNoInteractions(writer);
    }

    @Test
    void regenerationBlankResponseLogsOnlyStableCode() {
        RunSession session = session();
        stubPreference();
        when(sessions.findById(SESSION_CANARY)).thenReturn(Optional.of(session));
        when(aiClient.chat(anyString(), anyString(), anyString())).thenReturn("");

        List<ILoggingEvent> events = capture(() -> assertThat(
                service.generateFromSession(USER_CANARY, SESSION_CANARY)
        ).isNull());

        assertSingleStableEvent(
                events,
                "event=ai_report_regeneration_response_invalid errorCode=BLANK_RESPONSE"
        );
        assertNoSensitiveText(events);
        verifyNoInteractions(writer);
    }

    private void stubPreference() {
        UserPreference preference = UserPreference.builder()
                .fitnessLevel(UserPreference.FitnessLevel.BEGINNER)
                .targetDistanceKm(7.25F)
                .restingHeartRate(63)
                .build();
        when(preferences.findByUser_UserId(USER_CANARY))
                .thenReturn(Optional.of(preference));
    }

    private FinishRequest finishRequest() {
        return FinishRequest.builder()
                .summary(FinishRequest.Summary.builder()
                        .totalDistance(3712.345)
                        .duration(2261)
                        .avgPace(609)
                        .avgHeartRate(187)
                        .elevation(91.75)
                        .build())
                .build();
    }

    private RunSession session() {
        RunSession session = mock(RunSession.class);
        when(session.getTotalDistance()).thenReturn(3712.345);
        when(session.getDuration()).thenReturn(2261);
        when(session.getAvgPace()).thenReturn(609);
        when(session.getAvgHeartRate()).thenReturn(187);
        when(session.getElevation()).thenReturn(91.75);
        return session;
    }

    private List<ILoggingEvent> capture(Runnable invocation) {
        Logger logger = (Logger) LoggerFactory.getLogger(AiReportService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            invocation.run();
            return List.copyOf(appender.list);
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private void assertSingleStableEvent(List<ILoggingEvent> events, String expected) {
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage()).isEqualTo(expected);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    private void assertNoSensitiveText(List<ILoggingEvent> events) {
        List<String> visible = new ArrayList<>();
        events.forEach(event -> {
            visible.add(event.getFormattedMessage());
            if (event.getThrowableProxy() != null) {
                visible.add(event.getThrowableProxy().getMessage());
            }
        });
        assertThat(String.join("\n", visible)).doesNotContain(
                Long.toString(USER_CANARY),
                Long.toString(SESSION_CANARY),
                FAILURE_CANARY,
                "3712.345",
                "187",
                "91.75"
        );
    }
}
