package com.runningcity.report.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.global.client.gms.OpenAiClient;
import com.runningcity.onboarding.entity.UserPreference;
import com.runningcity.onboarding.repository.UserPreferenceRepository;
import com.runningcity.report.repository.RunSessionRepository;
import com.runningcity.run.dto.FinishRequest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AiSensitiveLoggingContractTest {
    private static final String SECRET_CANARY = "authorization-secret-canary";
    private static final String PROVIDER_BODY_CANARY = "provider-body-private-canary";
    private static final long USER_CANARY = 761_928_435L;
    private static final long SESSION_CANARY = 862_039_546L;

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void providerFailureThroughReportServiceExposesOnlyAllowlistedEvents()
            throws IOException {
        OpenAiClient client = failingClient(429, PROVIDER_BODY_CANARY);
        UserPreferenceRepository preferences = mock(UserPreferenceRepository.class);
        AiReportWriteService writer = mock(AiReportWriteService.class);
        when(preferences.findByUser_UserId(USER_CANARY)).thenReturn(Optional.of(
                UserPreference.builder()
                        .fitnessLevel(UserPreference.FitnessLevel.BEGINNER)
                        .targetDistanceKm(7.25F)
                        .restingHeartRate(63)
                        .build()
        ));
        AiReportService service = new AiReportService(
                client, preferences, mock(RunSessionRepository.class), writer
        );

        List<ILoggingEvent> events = captureBoth(() -> service.generateAndSave(
                USER_CANARY, SESSION_CANARY, FinishRequest.builder()
                        .summary(FinishRequest.Summary.builder()
                                .totalDistance(3761.928435)
                                .duration(2039)
                                .avgPace(546)
                                .avgHeartRate(193)
                                .elevation(86.25)
                                .build())
                        .build()
        ));

        assertThat(events).extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly(
                        "event=ai_provider_http_failed "
                                + "errorCode=PROVIDER_HTTP_ERROR status=429",
                        "event=ai_report_generation_failed errorCode=PROVIDER_CALL_FAILED"
                );
        assertThat(events).allSatisfy(event ->
                assertThat(event.getThrowableProxy()).isNull()
        );
        assertNoSensitiveText(events);
        verifyNoInteractions(writer);
    }

    @Test
    void approvedSourcesRejectPayloadIdentifierAndThrowableLoggingPatterns()
            throws IOException {
        String providerSource = Files.readString(Path.of(
                "src/main/java/com/runningcity/global/client/gms/OpenAiClient.java"
        ));
        String reportSource = Files.readString(Path.of(
                "src/main/java/com/runningcity/report/service/AiReportService.java"
        ));

        assertThat(providerSource).doesNotContain(
                "log.info(",
                "GMS 요청 JSON",
                "errBody",
                "body={}",
                "getMessage()",
                "readAllBytes()"
        );
        assertThat(reportSource).doesNotContain(
                "userId={}, sessionId={}",
                "log.error(\"[AI REPORT]",
                ", userId, sessionId",
                ", e);"
        );
    }

    private OpenAiClient failingClient(int status, String response) throws IOException {
        server = HttpServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0
        );
        server.createContext("/chat", exchange -> respond(exchange, status, response));
        server.start();

        OpenAiClient client = new OpenAiClient(new ObjectMapper());
        ReflectionTestUtils.setField(client, "apiKey", SECRET_CANARY);
        ReflectionTestUtils.setField(
                client, "baseUrl", "http://127.0.0.1:" + server.getAddress().getPort()
        );
        ReflectionTestUtils.setField(client, "openaiPath", "chat");
        return client;
    }

    private void respond(HttpExchange exchange, int status, String response) throws IOException {
        byte[] body = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private List<ILoggingEvent> captureBoth(Runnable invocation) {
        Logger providerLogger = (Logger) LoggerFactory.getLogger(OpenAiClient.class);
        Logger reportLogger = (Logger) LoggerFactory.getLogger(AiReportService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        providerLogger.addAppender(appender);
        reportLogger.addAppender(appender);
        try {
            invocation.run();
            return List.copyOf(appender.list);
        } finally {
            providerLogger.detachAppender(appender);
            reportLogger.detachAppender(appender);
            appender.stop();
        }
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
                SECRET_CANARY,
                PROVIDER_BODY_CANARY,
                Long.toString(USER_CANARY),
                Long.toString(SESSION_CANARY),
                "3761.928435",
                "193",
                "86.25"
        );
    }
}
