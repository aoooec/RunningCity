package com.runningcity.showroom;

import com.runningcity.showroom.dto.PrivacySettingRequest;
import com.runningcity.showroom.dto.PrivacySettingResponse;
import com.runningcity.showroom.mapper.PrivacySettingMapper;
import com.runningcity.showroom.service.PrivacySettingService;
import com.runningcity.support.PostgresIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 공개 설정 저장도 "조회 후 없으면 생성"이었다. user_id 유니크 제약을 건 뒤에는
 * 첫 저장이 동시에 오면 한쪽이 제약 위반으로 실패했다. 지금은 모두 성공하고 행은 하나여야 한다.
 */
@Import({PrivacySettingService.class, PrivacySettingMapper.class})
class PrivacySettingConcurrencyTest extends PostgresIntegrationTest {

    private static final int THREADS = 16;

    @Autowired
    PrivacySettingService privacySettingService;

    private PrivacySettingRequest request(boolean globalPublic, List<String> tags) {
        return PrivacySettingRequest.builder()
                .globalPublic(globalPublic)
                .showTotalRunning(true)
                .showMaxDistance(false)
                .showAvgPace(true)
                .showBestPace(false)
                .showHikingCount(true)
                .tags(tags)
                .build();
    }

    @Test
    @DisplayName("설정이 없는 사용자의 첫 저장 16건이 동시에 와도 모두 성공하고 행은 하나다")
    void concurrentFirstSavesCreateExactlyOneRow() throws Exception {
        long user = newUser(1);

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                privacySettingService.savePrivacySetting(user, request(false, List.of()));
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS); // 예외가 있으면 여기서 실패한다
        }
        pool.shutdown();

        Integer rows = jdbc.queryForObject("SELECT count(*) FROM privacy_settings WHERE user_id = ?", Integer.class, user);
        assertThat(rows).isEqualTo(1);

        PrivacySettingResponse saved = privacySettingService.getPrivacySetting(user);
        assertThat(saved.isGlobalPublic()).isFalse();
        assertThat(saved.isShowMaxDistance()).isFalse();
        assertThat(saved.isShowBestPace()).isFalse();
        assertThat(saved.isShowTotalRunning()).isTrue();
    }

    @Test
    @DisplayName("이미 설정이 있으면 값을 덮어쓰고 태그를 교체한다")
    void saveOverwritesExistingRowAndReplacesTags() {
        long user = newUser(1);
        privacySettingService.savePrivacySetting(user, request(false, List.of("old")));

        privacySettingService.savePrivacySetting(user, request(true, List.of("a", "b")));

        PrivacySettingResponse saved = privacySettingService.getPrivacySetting(user);
        assertThat(saved.isGlobalPublic()).isTrue();
        assertThat(saved.getTags()).containsExactlyInAnyOrder("a", "b");
        Integer rows = jdbc.queryForObject("SELECT count(*) FROM privacy_settings WHERE user_id = ?", Integer.class, user);
        assertThat(rows).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 내용의 저장 16건이 동시에 와도 모두 성공하고 태그는 요청한 그대로다 (사용자 10명 반복)")
    void concurrentSavesWithSameTagsAllSucceed() throws Exception {
        int usersWithFailure = 0;
        for (int round = 0; round < 10; round++) {
            long user = newUser(1);
            privacySettingService.savePrivacySetting(user, request(true, List.of("old")));

            ExecutorService pool = Executors.newFixedThreadPool(THREADS);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    // 설정 값은 그대로 두고 태그만 바꾼다. 설정 행에 UPDATE가 나가지 않는 경우다.
                    privacySettingService.savePrivacySetting(user, request(true, List.of("a", "b")));
                    return null;
                }));
            }
            start.countDown();
            int failed = 0;
            for (Future<?> f : futures) {
                try {
                    f.get(30, TimeUnit.SECONDS);
                } catch (java.util.concurrent.ExecutionException e) {
                    failed++;
                }
            }
            pool.shutdown();
            if (failed > 0) usersWithFailure++;

            assertThat(privacySettingService.getPrivacySetting(user).getTags()).containsExactlyInAnyOrder("a", "b");
        }
        assertThat(usersWithFailure).as("저장 요청이 하나라도 실패한 사용자 수").isZero();
    }

    @Test
    @DisplayName("한 요청에 같은 태그가 두 번 들어 있어도 저장되고 한 번만 남는다")
    void duplicateTagsInOneRequestAreSavedOnce() {
        long user = newUser(1);

        privacySettingService.savePrivacySetting(user, request(true, List.of("a", "b", "a")));

        assertThat(privacySettingService.getPrivacySetting(user).getTags()).containsExactly("a", "b");
    }

    @Test
    @DisplayName("요청에 태그 목록이 없으면 설정만 바꾸고 태그는 그대로 둔다")
    void missingTagListKeepsExistingTags() {
        long user = newUser(1);
        privacySettingService.savePrivacySetting(user, request(false, List.of("keep")));

        privacySettingService.savePrivacySetting(user, request(true, null));

        PrivacySettingResponse saved = privacySettingService.getPrivacySetting(user);
        assertThat(saved.isGlobalPublic()).isTrue();
        assertThat(saved.getTags()).containsExactly("keep");
    }

    @Test
    @DisplayName("묶음 조회는 사용자별로 단건 조회와 같은 값을 주고, 설정이 없으면 기본값(모두 공개)을 준다")
    void batchReadMatchesSingleRead() {
        long withSetting = newUser(1);
        long withoutSetting = newUser(1);
        privacySettingService.savePrivacySetting(withSetting, request(false, List.of("zeta", "alpha")));

        Map<Long, PrivacySettingResponse> batch =
                privacySettingService.getPrivacySettings(List.of(withSetting, withoutSetting));

        assertThat(batch).containsOnlyKeys(withSetting, withoutSetting);
        for (long user : List.of(withSetting, withoutSetting)) {
            assertThat(batch.get(user)).usingRecursiveComparison()
                    .isEqualTo(privacySettingService.getPrivacySetting(user));
        }
        assertThat(batch.get(withoutSetting).isGlobalPublic()).isTrue();
        assertThat(batch.get(withoutSetting).getTags()).isEmpty();
    }
}
