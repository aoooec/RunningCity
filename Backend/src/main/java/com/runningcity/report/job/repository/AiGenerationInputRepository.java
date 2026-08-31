package com.runningcity.report.job.repository;

import com.runningcity.report.job.entity.AiGenerationInput;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AiGenerationInputRepository extends JpaRepository<AiGenerationInput, Long> {
    Optional<AiGenerationInput> findBySessionIdAndInputKind(long sessionId, String inputKind);
}
