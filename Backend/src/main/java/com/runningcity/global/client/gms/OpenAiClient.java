package com.runningcity.global.client.gms;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class OpenAiClient {
    @Value("${gms.api.key}")
    private String apiKey;

    @Value("${gms.api.base-url}")
    private String baseUrl;

    @Value("${gms.path.openai}")
    private String openaiPath;

    private final RestClient restClient = RestClient.create();

    private final ObjectMapper objectMapper;

    public String chat(String model, String system, String user) {
        ChatRequest body = new ChatRequest(
                model,
                List.of(
                        new Message("system", system),
                        new Message("user", user)
                ),
                0.7,
                4096
        );

        String jsonBody;
        try {
            jsonBody = objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            log.error("event=ai_provider_request_failed errorCode=REQUEST_SERIALIZATION_FAILED");
            throw new IllegalStateException("Failed to serialize AI provider request");
        }

        String url = baseUrl + "/" + openaiPath;

        ChatResponse response;
        try {
            response = restClient.post()
                    .uri(url)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .body(jsonBody)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        int status = res.getStatusCode().value();
                        log.error(
                                "event=ai_provider_http_failed "
                                        + "errorCode=PROVIDER_HTTP_ERROR status={}",
                                status
                        );
                        throw new SanitizedProviderHttpException(status);
                    })
                    .body(ChatResponse.class);
        } catch (SanitizedProviderHttpException failure) {
            throw failure;
        } catch (RestClientException failure) {
            log.error("event=ai_provider_call_failed errorCode=PROVIDER_CALL_FAILED");
            throw new RestClientException("AI provider call failed");
        }

        if (response == null
                || response.choices() == null
                || response.choices().isEmpty()
                || response.choices().get(0).message() == null) {
            log.error("event=ai_provider_response_invalid errorCode=RESPONSE_SHAPE_INVALID");
            throw new IllegalStateException("AI provider response is invalid");
        }

        return response.choices().get(0).message().content();
    }

    // DTO
    public record Message(String role, String content) {}

    public record ChatRequest(
            String model,
            List<Message> messages,
            Double temperature,
            Integer max_tokens
    ) {}

    public record ChatResponse(List<Choice> choices) {
        public record Choice(Message message) {}
    }

    private static final class SanitizedProviderHttpException extends RestClientException {
        private SanitizedProviderHttpException(int status) {
            super("AI provider returned HTTP " + status);
        }
    }
}
