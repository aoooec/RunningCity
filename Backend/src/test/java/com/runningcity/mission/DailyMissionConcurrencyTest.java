package com.runningcity.mission;

import com.runningcity.global.config.JpaConfig;
import com.runningcity.mission.dto.DailyMissionResponse;
import com.runningcity.mission.service.DailyMissionService;
import com.runningcity.support.PostgresIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 오늘 미션은 "없으면 만든다". 같은 사용자의 첫 요청이 동시에 여러 건 오면
 * 유니크 제약이 없을 때는 행이 여러 개 생겼고, 제약만 있을 때는 진 요청이 예외로 끝났다.
 * 지금은 모든 요청이 성공하고 행은 하나여야 한다.
 */
@Import({DailyMissionService.class, JpaConfig.class})
class DailyMissionConcurrencyTest extends PostgresIntegrationTest {

    private static final int THREADS = 16;

    @Autowired
    DailyMissionService dailyMissionService;

    @Test
    @DisplayName("첫 요청 16건이 동시에 와도 모두 성공하고 미션 행은 하나다")
    void concurrentFirstRequestsCreateExactlyOneMission() throws Exception {
        long user = newUser(1);

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<DailyMissionResponse>> futures = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            Callable<DailyMissionResponse> task = () -> {
                start.await();
                return dailyMissionService.getTodayMission(user);
            };
            futures.add(pool.submit(task));
        }
        start.countDown();

        List<Long> missionIds = new ArrayList<>();
        for (Future<DailyMissionResponse> f : futures) {
            missionIds.add(f.get(30, TimeUnit.SECONDS).getMissionId()); // 예외가 있으면 여기서 실패한다
        }
        pool.shutdown();

        Integer rows = jdbc.queryForObject("SELECT count(*) FROM daily_mission WHERE user_id = ?", Integer.class, user);
        assertThat(rows).isEqualTo(1);
        assertThat(missionIds).hasSize(THREADS);
        assertThat(missionIds.stream().distinct()).hasSize(1);
    }

    @Test
    @DisplayName("이미 미션이 있으면 다시 조회해도 같은 행을 돌려준다")
    void secondRequestReturnsSameMission() {
        long user = newUser(1);

        DailyMissionResponse first = dailyMissionService.getTodayMission(user);
        DailyMissionResponse second = dailyMissionService.getTodayMission(user);

        assertThat(second.getMissionId()).isEqualTo(first.getMissionId());
        Integer rows = jdbc.queryForObject("SELECT count(*) FROM daily_mission WHERE user_id = ?", Integer.class, user);
        assertThat(rows).isEqualTo(1);
    }
}
