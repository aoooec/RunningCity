package com.runningcity.run.reflection.service;

import com.runningcity.run.reflection.port.ReflectionWaitStartPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReflectionWaitStartAdapter implements ReflectionWaitStartPort {
    private final ReflectionWaitStarter starter;

    @Override
    public void afterFirstAppliedPhoneFinish(long sessionId) {
        try {
            starter.start(sessionId);
        } catch (RuntimeException failure) {
            log.error(
                    "event=reflection_wait_start_failed errorCode=WAIT_START_FAILED"
            );
        }
    }
}
