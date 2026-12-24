package com.runningcity.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 테스트가 "지금"을 정하는 시계.
 * set으로 고정하고, thenReturn으로 다음 호출들이 돌려줄 시각을 줄 세울 수 있다(요청 도중 자정이 지나는 경우).
 */
public class MutableClock extends Clock {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private volatile Instant now = Instant.now();
    private final Deque<Instant> queued = new ArrayDeque<>();

    public void set(ZonedDateTime time) {
        synchronized (queued) {
            queued.clear();
            now = time.toInstant();
        }
    }

    /** 다음 호출부터 차례로 돌려줄 시각. 다 쓰면 마지막 시각에 머문다. */
    public void thenReturn(ZonedDateTime... times) {
        synchronized (queued) {
            for (ZonedDateTime t : times) queued.add(t.toInstant());
        }
    }

    @Override
    public Instant instant() {
        synchronized (queued) {
            if (!queued.isEmpty()) now = queued.poll();
            return now;
        }
    }

    @Override
    public ZoneId getZone() {
        return SEOUL;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }
}
