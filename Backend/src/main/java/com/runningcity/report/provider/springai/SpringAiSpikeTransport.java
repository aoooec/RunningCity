package com.runningcity.report.provider.springai;

import com.runningcity.report.provider.ProviderFailureNormalizer;
import com.runningcity.report.provider.ProviderFailureSignal;
import com.runningcity.report.provider.gateway.ProviderCallException;
import com.runningcity.report.provider.gateway.ProviderCallSpec;
import com.runningcity.report.provider.gateway.ProviderResponseMetadata;
import com.runningcity.report.provider.gateway.ProviderTransport;
import com.runningcity.report.provider.gateway.ProviderTransportResult;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.openai.api.ResponseFormat;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.ResponseErrorHandler;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class SpringAiSpikeTransport implements ProviderTransport {
    private static final String OPENAI_BASE_URL = "https://api.openai.com";
    private final OpenAiChatModel chatModel;
    private final String modelName;
    private final ProviderFailureNormalizer failureNormalizer;

    private SpringAiSpikeTransport(
            OpenAiChatModel chatModel,
            String modelName,
            ProviderFailureNormalizer failureNormalizer
    ) {
        this.chatModel = chatModel;
        this.modelName = modelName;
        this.failureNormalizer = failureNormalizer;
    }

    public static SpringAiSpikeTransport loopbackOnly(
            String baseUrl,
            String apiKey,
            String modelName,
            Duration timeout
    ) {
        return loopbackOnly(baseUrl, apiKey, modelName, timeout, timeout);
    }

    public static SpringAiSpikeTransport loopbackOnly(
            String baseUrl,
            String apiKey,
            String modelName,
            Duration connectTimeout,
            Duration readTimeout
    ) {
        requireLoopback(baseUrl);
        return create(baseUrl, apiKey, modelName, connectTimeout, readTimeout);
    }

    public static SpringAiSpikeTransport openAi(
            String apiKey,
            String modelName,
            Duration connectTimeout,
            Duration readTimeout
    ) {
        return create(
                OPENAI_BASE_URL, apiKey, modelName, connectTimeout, readTimeout
        );
    }

    static SpringAiSpikeTransport openAiOneShot(
            String apiKey,
            String modelName,
            Duration connectTimeout,
            Duration readTimeout
    ) {
        return openAi(apiKey, modelName, connectTimeout, readTimeout);
    }

    private static SpringAiSpikeTransport create(
            String baseUrl,
            String apiKey,
            String modelName,
            Duration connectTimeout,
            Duration readTimeout
    ) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("API key required");
        }
        if (modelName == null || modelName.isBlank()) {
            throw new IllegalArgumentException("model name required");
        }
        requirePositive(connectTimeout, "connect timeout");
        requirePositive(readTimeout, "read timeout");

        ProviderFailureNormalizer normalizer = new ProviderFailureNormalizer();
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        RestClient.Builder restClient = RestClient.builder().requestFactory(requestFactory);
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .restClientBuilder(restClient)
                .responseErrorHandler(new StableHttpErrorHandler(normalizer))
                .build();
        RetryTemplate noRetry = RetryTemplate.builder()
                .maxAttempts(1)
                .noBackoff()
                .build();
        OpenAiChatModel model = OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(OpenAiChatOptions.builder().model(modelName).build())
                .retryTemplate(noRetry)
                .build();
        return new SpringAiSpikeTransport(model, modelName, normalizer);
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("positive " + name + " required");
        }
    }

    @Override
    public ProviderTransportResult execute(ProviderCallSpec call) {
        Objects.requireNonNull(call, "call");
        long started = System.nanoTime();
        try {
            ResponseFormat format = ResponseFormat.builder()
                    .type(ResponseFormat.Type.JSON_SCHEMA)
                    .jsonSchema(ResponseFormat.JsonSchema.builder()
                            .name(call.outputSchema().name())
                            .schema(call.outputSchema().jsonSchema())
                            .strict(true)
                            .build())
                    .build();
            OpenAiChatOptions options = OpenAiChatOptions.builder()
                    .model(modelName)
                    .responseFormat(format)
                    .build();
            ChatResponse response = chatModel.call(new Prompt(call.prompt(), options));
            return mapResponse(response, elapsedMillis(started));
        } catch (ProviderCallException stable) {
            throw stable;
        } catch (RuntimeException failure) {
            throw classifyRuntime(failure);
        }
    }

    private ProviderTransportResult mapResponse(ChatResponse response, long latencyMillis) {
        if (response == null || response.getResults() == null
                || response.getResults().size() != 1) {
            throw stable(ProviderFailureSignal.RESPONSE_SHAPE);
        }
        Generation generation = response.getResult();
        String finishReason = generation.getMetadata().getFinishReason();
        if ("LENGTH".equalsIgnoreCase(finishReason)) {
            throw stable(ProviderFailureSignal.INCOMPLETE);
        }
        if ("CONTENT_FILTER".equalsIgnoreCase(finishReason)) {
            throw stable(ProviderFailureSignal.REFUSAL);
        }
        Object refusalValue = generation.getOutput().getMetadata().get("refusal");
        String refusal = refusalValue instanceof String text ? text : null;
        if (refusal != null && !refusal.isBlank()) {
            throw stable(ProviderFailureSignal.REFUSAL);
        }
        String content = generation.getOutput().getText();
        if (content == null || content.isBlank()) {
            throw stable(ProviderFailureSignal.CONTENT_MISSING);
        }
        Usage usage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
        ProviderResponseMetadata metadata = new ProviderResponseMetadata(
                response.getMetadata() == null ? null : response.getMetadata().getModel(),
                null,
                usage == null ? null : toLong(usage.getPromptTokens()),
                usage == null ? null : toLong(usage.getCompletionTokens()),
                usage == null ? null : toLong(usage.getTotalTokens()),
                latencyMillis
        );
        return new ProviderTransportResult(
                content.getBytes(StandardCharsets.UTF_8), metadata
        );
    }

    private ProviderCallException classifyRuntime(RuntimeException failure) {
        if (failure instanceof ResourceAccessException || hasCause(
                failure, java.net.http.HttpTimeoutException.class
        ) || hasCause(failure, java.net.SocketTimeoutException.class)) {
            ProviderFailureSignal signal = hasCause(
                    failure, java.net.http.HttpTimeoutException.class
            ) || hasCause(failure, java.net.SocketTimeoutException.class)
                    ? ProviderFailureSignal.TRANSPORT_TIMEOUT
                    : ProviderFailureSignal.TRANSPORT_CONNECTION;
            return stable(signal);
        }
        return stable(ProviderFailureSignal.ADAPTER_INTERNAL);
    }

    private boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        Throwable current = failure;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private ProviderCallException stable(ProviderFailureSignal signal) {
        return new ProviderCallException(failureNormalizer.normalize(signal, null, null));
    }

    private static Long toLong(Integer value) {
        return value == null ? null : value.longValue();
    }

    private static long elapsedMillis(long started) {
        return Math.max(0L, Duration.ofNanos(System.nanoTime() - started).toMillis());
    }

    private static void requireLoopback(String baseUrl) {
        URI uri = URI.create(Objects.requireNonNull(baseUrl, "baseUrl"));
        String host = uri.getHost();
        List<String> allowed = List.of("127.0.0.1", "::1", "localhost");
        if (!"http".equalsIgnoreCase(uri.getScheme()) || host == null
                || !allowed.contains(host.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("spike endpoint must be loopback HTTP");
        }
    }

    private static final class StableHttpErrorHandler implements ResponseErrorHandler {
        private final ProviderFailureNormalizer normalizer;

        private StableHttpErrorHandler(ProviderFailureNormalizer normalizer) {
            this.normalizer = normalizer;
        }

        @Override
        public boolean hasError(ClientHttpResponse response) throws IOException {
            return response.getStatusCode().isError();
        }

        @Override
        public void handleError(
                URI url,
                HttpMethod method,
                ClientHttpResponse response
        ) throws IOException {
            String retryAfter = response.getHeaders().getFirst("Retry-After");
            throw new ProviderCallException(normalizer.normalize(
                    ProviderFailureSignal.HTTP_STATUS,
                    response.getStatusCode().value(),
                    retryAfter
            ));
        }
    }
}
