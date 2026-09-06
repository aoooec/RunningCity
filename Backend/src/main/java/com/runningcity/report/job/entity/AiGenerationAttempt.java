package com.runningcity.report.job.entity;

import com.runningcity.report.job.domain.AiAttemptOutcome;
import com.runningcity.report.job.domain.AiJobErrorCode;
import com.runningcity.report.provider.ProviderValidationDetailCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "ai_generation_attempt")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AiGenerationAttempt {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "attempt_id")
    private Long id;

    @Column(name = "job_id", nullable = false, updatable = false)
    private Long jobId;

    @Column(name = "input_id", nullable = false, updatable = false)
    private Long inputId;

    @Column(name = "attempt_no", nullable = false, updatable = false)
    private Integer attemptNo;

    @Column(name = "input_schema_version", nullable = false, updatable = false)
    private Integer inputSchemaVersion;

    @Column(name = "input_sha256", nullable = false, updatable = false, length = 64)
    private String inputSha256;

    @Column(name = "worker_id", nullable = false, updatable = false, length = 120)
    private String workerId;

    @Column(name = "provider_call_count", nullable = false)
    private Short providerCallCount;

    @Column(name = "provider_call_started_at")
    private Instant providerCallStartedAt;

    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    private AiAttemptOutcome outcome;

    @Enumerated(EnumType.STRING)
    @Column(name = "error_code", length = 80)
    private AiJobErrorCode errorCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_validation_detail_code", length = 40)
    private ProviderValidationDetailCode providerValidationDetailCode;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;
}
