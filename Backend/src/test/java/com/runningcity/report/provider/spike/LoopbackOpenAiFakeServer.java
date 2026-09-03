package com.runningcity.report.provider.spike;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public final class LoopbackOpenAiFakeServer implements AutoCloseable {
    private final HttpServer server;
    private final ExecutorService executor;
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicInteger calls = new AtomicInteger();
    private volatile Scenario scenario;
    private volatile String lastPath;
    private volatile String lastRequestBody;

    public LoopbackOpenAiFakeServer(ApiFamily family) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "provider-spike-fake");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext(family.path, exchange -> handle(family, exchange));
        server.start();
    }

    public String origin() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public String responsesBaseUrl() {
        return origin() + "/v1";
    }

    public void use(Scenario next) {
        scenario = Objects.requireNonNull(next, "next");
        calls.set(0);
        lastPath = null;
        lastRequestBody = null;
    }

    public int calls() {
        return calls.get();
    }

    public String lastPath() {
        return lastPath;
    }

    public String lastRequestBody() {
        return lastRequestBody;
    }

    private void handle(ApiFamily family, HttpExchange exchange) throws IOException {
        calls.incrementAndGet();
        lastPath = exchange.getRequestURI().getPath();
        lastRequestBody = new String(
                exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8
        );
        Scenario active = Objects.requireNonNull(scenario, "scenario");
        if (!active.delay.isZero()) {
            try {
                Thread.sleep(active.delay);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                exchange.close();
                return;
            }
        }
        if (active.kind == Kind.CONNECTION_DROP) {
            exchange.close();
            return;
        }
        if (active.retryAfter != null) {
            exchange.getResponseHeaders().set("Retry-After", active.retryAfter);
        }
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.getResponseHeaders().set("x-request-id", "req_fake_123");
        byte[] body = active.httpStatus >= 400
                ? errorBody().getBytes(StandardCharsets.UTF_8)
                : successBody(family, active).getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(active.httpStatus, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private String successBody(ApiFamily family, Scenario active) throws IOException {
        return family == ApiFamily.CHAT_COMPLETIONS
                ? chatBody(active) : responsesBody(active);
    }

    private String chatBody(Scenario active) throws IOException {
        ObjectNode root = mapper.createObjectNode();
        root.put("id", "chatcmpl_fake_123");
        root.put("object", "chat.completion");
        root.put("created", 1_700_000_000L);
        root.put("model", "gpt-fake");
        ObjectNode choice = root.putArray("choices").addObject();
        choice.put("index", 0);
        ObjectNode message = choice.putObject("message");
        message.put("role", "assistant");
        if (active.kind == Kind.REFUSAL) {
            message.putNull("content");
            message.put("refusal", "private-refusal-body");
            choice.put("finish_reason", "stop");
        } else if (active.kind == Kind.CONTENT_MISSING) {
            message.put("content", "");
            message.putNull("refusal");
            choice.put("finish_reason", "stop");
        } else {
            message.put("content", active.output);
            message.putNull("refusal");
            choice.put("finish_reason", active.kind == Kind.INCOMPLETE ? "length" : "stop");
        }
        ObjectNode usage = root.putObject("usage");
        usage.put("prompt_tokens", 11);
        usage.put("completion_tokens", 7);
        usage.put("total_tokens", 18);
        return mapper.writeValueAsString(root);
    }

    private String responsesBody(Scenario active) throws IOException {
        ObjectNode root = mapper.createObjectNode();
        root.put("id", "resp_fake_123");
        root.put("object", "response");
        root.put("created_at", 1_700_000_000L);
        root.put("model", "gpt-fake");
        root.put("parallel_tool_calls", false);
        root.put("tool_choice", "auto");
        root.putArray("tools");
        root.put("status", active.kind == Kind.INCOMPLETE ? "incomplete" : "completed");

        ObjectNode message = root.putArray("output").addObject();
        message.put("id", "msg_fake_123");
        message.put("type", "message");
        message.put("role", "assistant");
        message.put("status", active.kind == Kind.INCOMPLETE ? "incomplete" : "completed");
        ArrayNode content = message.putArray("content");
        if (active.kind == Kind.REFUSAL) {
            ObjectNode refusal = content.addObject();
            refusal.put("type", "refusal");
            refusal.put("refusal", "private-refusal-body");
        } else if (active.kind != Kind.CONTENT_MISSING) {
            ObjectNode text = content.addObject();
            text.put("type", "output_text");
            text.put("text", active.output);
            text.putArray("annotations");
        }

        ObjectNode usage = root.putObject("usage");
        usage.put("input_tokens", 11);
        ObjectNode inputDetails = usage.putObject("input_tokens_details");
        inputDetails.put("cached_tokens", 0);
        inputDetails.put("cache_write_tokens", 0);
        usage.put("output_tokens", 7);
        usage.putObject("output_tokens_details").put("reasoning_tokens", 0);
        usage.put("total_tokens", 18);
        return mapper.writeValueAsString(root);
    }

    private String errorBody() {
        return "{\"error\":{\"message\":\"private-provider-error-body\","
                + "\"type\":\"fake_error\",\"code\":\"fake\"}}";
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    public enum ApiFamily {
        CHAT_COMPLETIONS("/v1/chat/completions"),
        RESPONSES("/v1/responses");

        private final String path;

        ApiFamily(String path) {
            this.path = path;
        }
    }

    public enum Kind {
        OUTPUT,
        REFUSAL,
        INCOMPLETE,
        CONTENT_MISSING,
        CONNECTION_DROP
    }

    public record Scenario(
            int httpStatus,
            Kind kind,
            String output,
            String retryAfter,
            Duration delay
    ) {
        public Scenario {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(delay, "delay");
        }

        public static Scenario output(String output) {
            return new Scenario(200, Kind.OUTPUT, output, null, Duration.ZERO);
        }

        public static Scenario refusal() {
            return new Scenario(200, Kind.REFUSAL, null, null, Duration.ZERO);
        }

        public static Scenario incomplete(String output) {
            return new Scenario(200, Kind.INCOMPLETE, output, null, Duration.ZERO);
        }

        public static Scenario contentMissing() {
            return new Scenario(200, Kind.CONTENT_MISSING, null, null, Duration.ZERO);
        }

        public static Scenario http(int status, String retryAfter) {
            return new Scenario(status, Kind.OUTPUT, null, retryAfter, Duration.ZERO);
        }

        public static Scenario delayed(String output, Duration delay) {
            return new Scenario(200, Kind.OUTPUT, output, null, delay);
        }

        public static Scenario connectionDrop() {
            return new Scenario(200, Kind.CONNECTION_DROP, null, null, Duration.ZERO);
        }
    }
}
