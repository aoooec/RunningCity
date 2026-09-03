package com.runningcity.run.reflection.service;

import com.runningcity.run.reflection.repository.JdbcRunReflectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ReflectionWaitStarter {
    private final JdbcRunReflectionRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean start(long sessionId) {
        return repository.startWaitFromFinishTimestamp(sessionId);
    }
}
