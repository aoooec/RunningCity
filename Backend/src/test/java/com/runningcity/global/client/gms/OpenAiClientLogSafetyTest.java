package com.runningcity.global.client.gms;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpenAiClientLogSafetyTest {
    private static final String SYSTEM_CANARY = "system-canary-reflection-private";
    private static final String USER_CANARY = "user-canary-gps-37.123-hr-187";
    private static final String KEY_CANARY = "credential-canary-secret";
    private static final String BODY_CANARY = "provider-body-canary-private";

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void successDoesNotLogRequestPromptSecretOrResponse() throws IOException {
        String responseCanary = "response-canary-private";
        OpenAiClient client = client(200, """
                {"choices":[{"message":{"role":"assistant","content":"%s"}}]}
                """.formatted(responseCanary));

        Capture capture = capture(() -> assertThat(
                client.chat("model-canary", SYSTEM_CANARY, USER_CANARY)
        ).isEqualTo(responseCanary));

        assertThat(capture.events()).isEmpty();
        assertNoCanary(capture, SYSTEM_CANARY, USER_CANARY, KEY_CANARY, responseCanary);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 429, 500})
    void httpFailureKeepsOnlyStatusAndStableCode(int status) throws IOException {
        OpenAiClient client = client(status, BODY_CANARY);

        Capture capture = capture(() -> assertThatThrownBy(
                () -> client.chat("model-canary", SYSTEM_CANARY, USER_CANARY)
        ).isInstanceOf(RestClientException.class)
                .hasMessage("AI provider returned HTTP " + status)
                .hasNoCause());

        assertThat(capture.events()).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage()).isEqualTo(
                    "event=ai_provider_http_failed "
                            + "errorCode=PROVIDER_HTTP_ERROR status=" + status
            );
            assertThat(event.getThrowableProxy()).isNull();
        });
        assertNoCanary(capture, SYSTEM_CANARY, USER_CANARY, KEY_CANARY, BODY_CANARY);
    }

    @Test
    void malformedResponseMapsDecoderDetailsToStableFailure() throws IOException {
        OpenAiClient client = client(200, "{" + BODY_CANARY);

        Capture capture = capture(() -> assertThatThrownBy(
                () -> client.chat("model-canary", SYSTEM_CANARY, USER_CANARY)
        ).isInstanceOf(RestClientException.class)
                .hasMessage("AI provider call failed")
                .hasNoCause());

        assertStableSingleEvent(
                capture, "event=ai_provider_call_failed errorCode=PROVIDER_CALL_FAILED"
        );
        assertNoCanary(capture, SYSTEM_CANARY, USER_CANARY, KEY_CANARY, BODY_CANARY);
    }

    @Test
    void nullResponseMapsShapeToStableFailure() throws IOException {
        OpenAiClient client = client(200, "null");

        Capture capture = capture(() -> assertThatThrownBy(
                () -> client.chat("model-canary", SYSTEM_CANARY, USER_CANARY)
        ).isInstanceOf(IllegalStateException.class)
                .hasMessage("AI provider response is invalid")
                .hasNoCause());

        assertStableSingleEvent(
                capture,
                "event=ai_provider_response_invalid errorCode=RESPONSE_SHAPE_INVALID"
        );
        assertNoCanary(capture, SYSTEM_CANARY, USER_CANARY, KEY_CANARY);
    }

    @Test
    void serializationFailureDropsOriginalMessageAndCause() throws Exception {
        ObjectMapper mapper = mock(ObjectMapper.class);
        when(mapper.writeValueAsString(any())).thenThrow(
                new JsonProcessingException(BODY_CANARY) { }
        );
        OpenAiClient client = configuredClient(mapper, "http://127.0.0.1", "unused");

        Capture capture = capture(() -> assertThatThrownBy(
                () -> client.chat("model-canary", SYSTEM_CANARY, USER_CANARY)
        ).isInstanceOf(IllegalStateException.class)
                .hasMessage("Failed to serialize AI provider request")
                .hasNoCause());

        assertStableSingleEvent(
                capture,
                "event=ai_provider_request_failed errorCode=REQUEST_SERIALIZATION_FAILED"
        );
        assertNoCanary(capture, SYSTEM_CANARY, USER_CANARY, KEY_CANARY, BODY_CANARY);
    }

    private OpenAiClient client(int status, String response) throws IOException {
        server = HttpServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0
        );
        server.createContext("/chat", exchange -> respond(exchange, status, response));
        server.start();
        return configuredClient(
                new ObjectMapper(),
                "http://127.0.0.1:" + server.getAddress().getPort(),
                "chat"
        );
    }

    private OpenAiClient configuredClient(ObjectMapper mapper, String baseUrl, String path) {
        OpenAiClient client = new OpenAiClient(mapper);
        ReflectionTestUtils.setField(client, "apiKey", KEY_CANARY);
        ReflectionTestUtils.setField(client, "baseUrl", baseUrl);
        ReflectionTestUtils.setField(client, "openaiPath", path);
        return client;
    }

    private void respond(HttpExchange exchange, int status, String response) throws IOException {
        byte[] body = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private Capture capture(Runnable invocation) {
        Logger logger = (Logger) LoggerFactory.getLogger(OpenAiClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        Throwable failure = null;
        try {
            invocation.run();
        } catch (Throwable thrown) {
            failure = thrown;
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
        if (failure != null) {
            throw new AssertionError("test assertion failed", failure);
        }
        return new Capture(List.copyOf(appender.list));
    }

    private void assertStableSingleEvent(Capture capture, String message) {
        assertThat(capture.events()).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage()).isEqualTo(message);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    private void assertNoCanary(Capture capture, String... canaries) {
        List<String> visible = new ArrayList<>();
        capture.events().forEach(event -> {
            visible.add(event.getFormattedMessage());
            if (event.getThrowableProxy() != null) {
                visible.add(event.getThrowableProxy().getMessage());
            }
        });
        String joined = String.join("\n", visible);
        assertThat(joined).doesNotContain(canaries);
    }

    private record Capture(List<ILoggingEvent> events) {
    }
}
