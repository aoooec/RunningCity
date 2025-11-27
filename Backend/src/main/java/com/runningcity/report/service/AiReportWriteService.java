package com.runningcity.report.service;

import com.runningcity.report.entity.RunAiReport;
import com.runningcity.report.repository.RunAiReportRepository;
import com.runningcity.run.entity.RunSession;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AiReportWriteService {
    private final RunAiReportRepository aiReportRepository;

    @Transactional
    public void saveAiReport(RunSession session, String model, String content) {
        aiReportRepository.save(
                RunAiReport.builder()
                        .runSession(session)
                        .model(model)
                        .content(content)
                        .build()
        );
    }
}
