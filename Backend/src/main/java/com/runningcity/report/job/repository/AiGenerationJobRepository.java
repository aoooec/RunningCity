package com.runningcity.report.job.repository;

import com.runningcity.report.job.domain.AiJobType;
import com.runningcity.report.job.entity.AiGenerationJob;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AiGenerationJobRepository extends JpaRepository<AiGenerationJob, Long> {
    Optional<AiGenerationJob> findBySessionIdAndJobType(long sessionId, AiJobType jobType);
}
