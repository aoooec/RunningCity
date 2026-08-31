package com.runningcity.report.job.entity;

import com.runningcity.report.job.domain.AiJobErrorCode;
import com.runningcity.report.job.domain.AiJobState;
import com.runningcity.report.job.domain.AiJobType;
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
@Table(name = "ai_generation_job")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AiGenerationJob {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "job_id")
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "session_id", nullable = false, updatable = false)
    private Long sessionId;

    @Column(name = "input_id", updatable = false)
    private Long inputId;

    @Enumerated(EnumType.STRING)
    @Column(name = "job_type", nullable = false, updatable = false, length = 40)
    private AiJobType jobType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private AiJobState state;

    @Column(name = "attempt_count", nullable = false)
    private Integer attemptCount;

    @Column(name = "max_attempts", nullable = false, updatable = false)
    private Integer maxAttempts;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "lease_owner", length = 120)
    private String leaseOwner;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "last_error_code", length = 80)
    private AiJobErrorCode lastErrorCode;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false)
    private Instant updatedAt;

    private AiGenerationJob(long userId, long sessionId, long inputId, int maxAttempts) {
        this.userId = userId;
        this.sessionId = sessionId;
        this.inputId = inputId;
        this.jobType = AiJobType.RUN_REPORT_COMPAT;
        this.state = AiJobState.PENDING;
        this.attemptCount = 0;
        this.maxAttempts = maxAttempts;
    }

    public static AiGenerationJob pending(
            long userId,
            long sessionId,
            long inputId,
            int maxAttempts
    ) {
        if (maxAttempts < 1 || maxAttempts > 10) {
            throw new IllegalArgumentException("maxAttempts must be between 1 and 10");
        }
        return new AiGenerationJob(userId, sessionId, inputId, maxAttempts);
    }
}
