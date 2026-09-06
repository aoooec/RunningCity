package com.runningcity.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.runningcity.RunningCityApplication;
import com.runningcity.report.coaching.config.CoachingJobDispatcher;
import com.runningcity.report.provider.ProviderFailure;
import com.runningcity.report.provider.ProviderFailureCode;
import com.runningcity.report.provider.RetryAfterObservation;
import com.runningcity.report.provider.gateway.ProviderCallException;
import com.runningcity.report.provider.gateway.ProviderCallSpec;
import com.runningcity.report.provider.gateway.ProviderResponseMetadata;
import com.runningcity.report.provider.gateway.ProviderTransport;
import com.runningcity.report.provider.gateway.ProviderTransportResult;
import org.springframework.boot.SpringApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/** Test-runtime-only application used by the deterministic browser journey contract. */
public final class CoachingJourneyContractApplication {
    private CoachingJourneyContractApplication() {
    }

    public static void main(String[] args) {
        SpringApplication.run(
                new Class<?>[]{RunningCityApplication.class, ContractConfiguration.class},
                args
        );
    }

    @Configuration(proxyBeanMethods = false)
    @Profile("coaching-e2e")
    static class ContractConfiguration {
        @Bean
        ProviderTransport deterministicCoachingProvider(
                JdbcClient jdbc,
                ObjectMapper objectMapper
        ) {
            return new DeterministicCoachingProvider(jdbc, objectMapper);
        }

    }

    static final class DeterministicCoachingProvider implements ProviderTransport {
        private static final long RETRY_ONCE_DISTANCE = 4_900L;
        private static final long FINAL_FAILURE_DISTANCE = 5_300L;
        private static final long RESTART_DISTANCE = 5_400L;

        private final JdbcClient jdbc;
        private final ObjectMapper objectMapper;

        DeterministicCoachingProvider(JdbcClient jdbc, ObjectMapper objectMapper) {
            this.jdbc = jdbc;
            this.objectMapper = objectMapper;
        }

        @Override
        public ProviderTransportResult execute(ProviderCallSpec call) {
            JsonNode input = projectedInput(call.prompt());
            Long distance = input.path("current_distance").hasNonNull("metres")
                    ? input.path("current_distance").path("metres").longValue()
                    : null;

            if (near(distance, RETRY_ONCE_DISTANCE)
                    && increment("retry-once") == 1) {
                throw retryableFailure();
            }
            if (near(distance, FINAL_FAILURE_DISTANCE)) {
                return result("{}");
            }
            if (near(distance, RESTART_DISTANCE)
                    && increment("restart-stall") == 1) {
                stallUntilInterrupted();
            }
            return result(successBody(input));
        }

        private boolean near(Long actual, long expected) {
            return actual != null && Math.abs(actual - expected) <= 25L;
        }

        private JsonNode projectedInput(String prompt) {
            try {
                int separator = prompt.lastIndexOf('\n');
                return objectMapper.readTree(prompt.substring(separator + 1));
            } catch (Exception invalidContractInput) {
                throw new ProviderCallException(new ProviderFailure(
                        ProviderFailureCode.REQUEST_REJECTED,
                        false,
                        RetryAfterObservation.unavailable()
                ));
            }
        }

        private String successBody(JsonNode input) {
            ObjectNode root = objectMapper.createObjectNode();
            root.put("output_kind", "RUN_COACHING_RESULT");
            root.put("schema_version", 1);
            String branch = input.path("branch").textValue();
            root.put("result_kind", branch);

            String evidence = input.path("available_evidence_refs").get(0).textValue();
            ObjectNode report = root.putObject("report");
            boolean hasPriorRecord = false;
            for (JsonNode value : input.path("available_evidence_refs")) {
                if (value.asText().startsWith("PRIOR_")) {
                    hasPriorRecord = true;
                    break;
                }
            }
            report.put("text", hasPriorRecord
                    ? "이번 달리기와 최근 기록을 바탕으로 다음 목표를 준비했어요."
                    : "이번 달리기 기록을 바탕으로 다음 목표를 준비했어요.");
            report.putArray("evidence_refs").add(evidence);

            if ("PROPOSAL".equals(branch)) {
                long target = input.path("envelope")
                        .path("inclusive_lower_bound_metres").longValue();
                ObjectNode proposal = root.putObject("proposal");
                proposal.put("metric", "DISTANCE");
                proposal.put("operator", "GTE");
                proposal.put("unit", "METRES");
                proposal.put("target_metres", target);
                proposal.put("reason", hasPriorRecord
                        ? "이번 달리기와 최근 기록을 바탕으로 AI가 제안하는 다음 목표예요."
                        : "이번 달리기를 바탕으로 AI가 제안하는 다음 목표예요.");
                ArrayNode proposalEvidence = proposal.putArray("evidence_refs");
                proposalEvidence.add(evidence);
            }
            try {
                return objectMapper.writeValueAsString(root);
            } catch (Exception impossible) {
                throw new IllegalStateException("contract output serialization failed", impossible);
            }
        }

        private int increment(String key) {
            return jdbc.sql("""
                    INSERT INTO rcv2_e2e_provider_state (scenario_key, call_count)
                    VALUES (:key, 1)
                    ON CONFLICT (scenario_key) DO UPDATE
                       SET call_count = rcv2_e2e_provider_state.call_count + 1
                    RETURNING call_count
                    """)
                    .param("key", key)
                    .query(Integer.class)
                    .single();
        }

        private ProviderCallException retryableFailure() {
            return new ProviderCallException(new ProviderFailure(
                    ProviderFailureCode.HTTP_503,
                    true,
                    RetryAfterObservation.unavailable()
            ));
        }

        private void stallUntilInterrupted() {
            try {
                Thread.sleep(Duration.ofMinutes(5));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw retryableFailure();
            }
        }

        private ProviderTransportResult result(String body) {
            return new ProviderTransportResult(
                    body.getBytes(StandardCharsets.UTF_8),
                    new ProviderResponseMetadata(
                            "deterministic-fake", null, null, null, null, 0L
                    )
            );
        }
    }

    @RestController
    @Profile("coaching-e2e")
    @RequestMapping("/__contract")
    static final class ContractControlController {
        private final JdbcClient jdbc;
        private final CoachingJobDispatcher dispatcher;

        ContractControlController(JdbcClient jdbc, CoachingJobDispatcher dispatcher) {
            this.jdbc = jdbc;
            this.dispatcher = dispatcher;
        }

        @PostMapping("/worker/wake")
        Map<String, Object> wakeWorker() {
            dispatcher.wake();
            return Map.of("accepted", true);
        }

        @PostMapping("/sessions/{sessionId}/expire-reflection")
        Map<String, Object> expireReflection(@PathVariable long sessionId) {
            int updated = jdbc.sql("""
                    UPDATE run_session
                       SET reflection_terminal_reason = 'TIMED_OUT',
                           reflection_terminal_at = reflection_deadline_at
                     WHERE session_id = :sessionId
                       AND reflection_terminal_reason IS NULL
                    """)
                    .param("sessionId", sessionId)
                    .update();
            return Map.of("updated", updated);
        }

        @PostMapping("/provider/{scenarioKey}/reset")
        Map<String, Object> resetProvider(@PathVariable String scenarioKey) {
            int deleted = jdbc.sql("""
                    DELETE FROM rcv2_e2e_provider_state WHERE scenario_key = :key
                    """)
                    .param("key", scenarioKey)
                    .update();
            return Map.of("deleted", deleted);
        }

        @GetMapping("/provider/{scenarioKey}")
        Map<String, Object> providerState(@PathVariable String scenarioKey) {
            int count = jdbc.sql("""
                    SELECT call_count FROM rcv2_e2e_provider_state
                    WHERE scenario_key = :key
                    """)
                    .param("key", scenarioKey)
                    .query(Integer.class)
                    .optional()
                    .orElse(0);
            return Map.of("callCount", count);
        }
    }
}
