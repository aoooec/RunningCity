package com.runningcity.report.job.repository;

import com.runningcity.report.job.entity.AiGenerationAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AiGenerationAttemptRepository extends JpaRepository<AiGenerationAttempt, Long> {
    List<AiGenerationAttempt> findByJobIdOrderByAttemptNo(long jobId);
}
