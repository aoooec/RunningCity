package com.runningcity.report.job.contract;

import com.runningcity.RunningCityApplication;
import com.runningcity.report.job.port.AiModelFailure;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.port.AiModelRequest;
import com.runningcity.report.job.port.AiModelResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

public final class AiRecoveryContractApplication {
    private AiRecoveryContractApplication() {
    }

    public static void main(String[] args) {
        SpringApplication.run(
                new Class<?>[]{RunningCityApplication.class, ContractAdapter.class},
                args
        );
    }

    @Configuration
    @Profile("ai-recovery-contract")
    static class ContractAdapter {
        @Bean
        AiModelPort contractAiModelPort(
                @Value("${runningcity.ai.recovery.contract-provider-url}") URI endpoint
        ) {
            return (request, timeout) -> call(endpoint, request, timeout);
        }

        private AiModelResult call(
                URI endpoint,
                AiModelRequest ignored,
                Duration timeout
        ) {
            try {
                HttpURLConnection connection = (HttpURLConnection) endpoint.toURL()
                        .openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(Math.toIntExact(timeout.toMillis()));
                connection.setReadTimeout(Math.toIntExact(timeout.toMillis()));
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(0);
                connection.connect();
                int status = connection.getResponseCode();
                if (status == 200) {
                    String content = new String(
                            connection.getInputStream().readAllBytes(),
                            StandardCharsets.UTF_8
                    );
                    return new AiModelResult("local-contract-v1", content);
                }
                if (status == 429) {
                    throw new AiModelFailure(AiModelFailure.Kind.RATE_LIMIT);
                }
                if (status >= 500) {
                    throw new AiModelFailure(AiModelFailure.Kind.SERVER_5XX);
                }
                throw new AiModelFailure(AiModelFailure.Kind.PERMANENT);
            } catch (java.net.SocketTimeoutException timeoutFailure) {
                throw new AiModelFailure(AiModelFailure.Kind.TIMEOUT);
            } catch (AiModelFailure failure) {
                throw failure;
            } catch (Exception infrastructure) {
                throw new AiModelFailure(AiModelFailure.Kind.TEMPORARY_INFRASTRUCTURE);
            }
        }
    }
}
