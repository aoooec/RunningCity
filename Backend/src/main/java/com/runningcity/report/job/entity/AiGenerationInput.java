package com.runningcity.report.job.entity;

import com.runningcity.report.job.input.V1ReportCompatCanonicalizer;
import com.runningcity.report.job.input.V1ReportCompatInputV1;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "ai_generation_input")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AiGenerationInput {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "input_id")
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "session_id", nullable = false, updatable = false)
    private Long sessionId;

    @Column(name = "input_kind", nullable = false, updatable = false, length = 40)
    private String inputKind;

    @Column(name = "schema_version", nullable = false, updatable = false)
    private Integer schemaVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "canonical_payload", nullable = false, updatable = false, columnDefinition = "jsonb")
    private String canonicalPayload;

    @Column(name = "canonical_sha256", nullable = false, updatable = false, length = 64)
    private String canonicalSha256;

    @Column(name = "input_frozen_at", nullable = false, insertable = false, updatable = false)
    private Instant frozenAt;

    private AiGenerationInput(
            long userId,
            long sessionId,
            String canonicalPayload,
            String canonicalSha256
    ) {
        this.userId = userId;
        this.sessionId = sessionId;
        this.inputKind = V1ReportCompatInputV1.INPUT_KIND;
        this.schemaVersion = V1ReportCompatInputV1.SCHEMA_VERSION;
        this.canonicalPayload = canonicalPayload;
        this.canonicalSha256 = canonicalSha256;
    }

    public static AiGenerationInput freeze(
            long userId,
            long sessionId,
            V1ReportCompatInputV1 input
    ) {
        V1ReportCompatCanonicalizer.CanonicalInput canonical =
                V1ReportCompatCanonicalizer.canonicalize(input);
        return new AiGenerationInput(
                userId, sessionId, canonical.json(), canonical.sha256()
        );
    }
}
