package com.runningcity.mission.service;

import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.mission.dto.DailyMissionResponse;
import com.runningcity.mission.entity.DailyMission;
import com.runningcity.mission.repository.DailyMissionRepository;
import com.runningcity.mission.repository.RunSessionReadRepository;
import com.runningcity.user.repository.UserRepository;
import com.runningcity.onboarding.entity.UserPreference;
import com.runningcity.onboarding.repository.UserPreferenceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;

@Service
@Transactional
public class DailyMissionService {

    private static final double DEFAULT_TARGET_KM = 5.0;
    private static final double METERS_PER_KM = 1000.0;

    // 🔴 개발용: run_session에 기록 없으면 이 값으로 오늘 뛴 거리로 간주
    private static final boolean DEV_FAKE_TODAY_KM = false;
    private static final double DEV_FAKE_KM_VALUE = 5.0;

    private final DailyMissionRepository dailyMissionRepository;
    private final UserPreferenceRepository userPreferenceRepository;
    private final RunSessionReadRepository runSessionReadRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public DailyMissionService(
            DailyMissionRepository dailyMissionRepository,
            UserPreferenceRepository userPreferenceRepository,
            RunSessionReadRepository runSessionReadRepository,
            UserRepository userRepository,
            Clock clock
    ) {
        this.dailyMissionRepository = dailyMissionRepository;
        this.userPreferenceRepository = userPreferenceRepository;
        this.runSessionReadRepository = runSessionReadRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    private ZonedDateTime nowSeoul() {
        return ZonedDateTime.now(clock).withZoneSameInstant(ZoneId.of("Asia/Seoul"));
    }

    private ZonedDateTime todayStartSeoul() {
        return nowSeoul().toLocalDate().atStartOfDay(ZoneId.of("Asia/Seoul"));
    }

    /**
     * 오늘 미션 조회
     */
    public DailyMissionResponse getTodayMission(Long userId) {
        // "오늘"은 요청당 한 번만 정한다. 시작과 끝을 따로 읽으면 그 사이에 자정이 지날 때 범위가 이틀이 된다.
        ZonedDateTime todayStart = todayStartSeoul();
        ZonedDateTime todayEnd = todayStart.plusDays(1);

        double targetKm = loadTargetKm(userId);
        double todayRunKm = loadTodayRunKm(userId, todayStart, todayEnd);

        DailyMission mission = dailyMissionRepository.findByUserIdAndDate(userId, todayStart)
                .orElseGet(() -> createDefaultMission(userId, todayStart, targetKm));

        mission.setTargetKm(targetKm);
        mission.setCurrentKm(todayRunKm);
        mission.setCompleted(todayRunKm >= targetKm);
        mission.setUpdatedAt(nowSeoul());

        DailyMission saved = dailyMissionRepository.save(mission);
        return toResponse(saved);
    }

    /**
     * 오늘 보상 수령
     */
    public DailyMissionResponse claimToday(Long userId) {
        // "오늘"은 요청당 한 번만 정한다. 시작과 끝을 따로 읽으면 그 사이에 자정이 지날 때 범위가 이틀이 된다.
        ZonedDateTime todayStart = todayStartSeoul();
        ZonedDateTime todayEnd = todayStart.plusDays(1);

        DailyMission mission = dailyMissionRepository.findByUserIdAndDate(userId, todayStart)
                .orElseThrow(() -> new IllegalArgumentException(CommonResponseCode.DAILY_MISSION_NOT_FOUND.getMessage()));

        double targetKm = loadTargetKm(userId);
        double todayRunKm = loadTodayRunKm(userId, todayStart, todayEnd);

        mission.setTargetKm(targetKm);
        mission.setCurrentKm(todayRunKm);
        mission.setCompleted(todayRunKm >= targetKm);

        if (!mission.isCompleted()) {
            throw new IllegalArgumentException(CommonResponseCode.DAILY_MISSION_NOT_COMPLETED.getMessage());
        }
        // 읽어 온 claimed 값으로 판단하지 않는다. 동시에 온 수령 요청도 같은 "받지 않음"을 읽었을 수 있다.
        // DB에서 "받지 않았으면 받음으로" 바꾸는 데 성공한 요청만 적립으로 넘어간다.
        if (dailyMissionRepository.markClaimedIfUnclaimed(mission.getMissionId()) == 0) {
            throw new IllegalArgumentException(CommonResponseCode.DAILY_MISSION_ALREADY_CLAIMED.getMessage());
        }

        /*
         * ===== 보상 로직 =====
         * 기본 EXP = 거리 × 10
         * 연속 운동 보너스 = 일수 × 5 (최대 50)
         * 크레딧 전환 = 총 EXP ÷ 20 (결과는 내림)
         */
        long baseExp = Math.round(todayRunKm * 10);   // ex) 5km -> 50 EXP

        // TODO: 실제 연속운동일수 저장되면 여기서 조회
        int consecutiveDays = 0;
        long streakBonus = Math.min(consecutiveDays * 5L, 50L);

        long totalExpToAdd = baseExp + streakBonus;

        long creditToAdd = totalExpToAdd / 20; // 5% 전환

        // users 테이블에 경험치/크레딧 적립
        userRepository.addExpAndCredit(userId, totalExpToAdd, creditToAdd);

        // 미션 상태 마무리
        mission.setClaimed(true);
        mission.setUpdatedAt(nowSeoul());

        DailyMission saved = dailyMissionRepository.save(mission);
        return toResponse(saved);
    }

    /**
     * 테스트용 초기화
     */
    public void resetToday(Long userId) {
        ZonedDateTime todayStart = todayStartSeoul();
        double targetKm = loadTargetKm(userId);

        DailyMission mission = dailyMissionRepository.findByUserIdAndDate(userId, todayStart)
                .orElseGet(() -> createDefaultMission(userId, todayStart, targetKm));

        mission.setCurrentKm(0.0);
        mission.setCompleted(false);
        mission.setClaimed(false);
        mission.setTargetKm(targetKm);
        mission.setUpdatedAt(nowSeoul());

        dailyMissionRepository.save(mission);
    }

    private DailyMission createDefaultMission(Long userId, ZonedDateTime date, double targetKm) {
        // 첫 요청이 동시에 두 건 오면 둘 다 "없음"을 보고 여기로 온다.
        // 먼저 커밋한 쪽의 행만 남기고, 진 쪽은 그 행을 다시 읽어 쓴다.
        dailyMissionRepository.insertIfAbsent(userId, date, targetKm);
        return dailyMissionRepository.findByUserIdAndDate(userId, date)
                .orElseThrow(() -> new IllegalStateException("daily_mission row missing after insertIfAbsent"));
    }

    private DailyMissionResponse toResponse(DailyMission mission) {
        int progress = 0;
        if (mission.getTargetKm() > 0) {
            progress = (int) Math.min(
                    100,
                    Math.round((mission.getCurrentKm() / mission.getTargetKm()) * 100.0)
            );
        }

        return DailyMissionResponse.builder()
                .missionId(mission.getMissionId())
                .userId(mission.getUserId())
                .missionDate(mission.getDate())
                .targetKm(mission.getTargetKm())
                .currentKm(mission.getCurrentKm())
                .progressPercent(progress)
                .completed(mission.isCompleted())
                .claimed(mission.isClaimed())
                .updatedAt(mission.getUpdatedAt())
                .build();
    }

    /**
     * 온보딩에서 목표 km 읽기
     */
    private double loadTargetKm(Long userId) {
        return userPreferenceRepository.findByUser_UserId(userId)
                .map(UserPreference::getTargetDistanceKm)
                .filter(km -> km != null && km > 0)
                .orElse((float) DEFAULT_TARGET_KM);
    }

    /**
     * run_session 테이블에서 오늘 뛴 거리 합계를 km로 읽기
     * total_distance는 미터로 저장된다(리포트도 1000으로 나눠 km로 보여 준다). 목표는 km라서 여기서 맞춘다.
     * + 개발 중이면 0일 때 강제로 값 채우기
     */
    private double loadTodayRunKm(Long userId, ZonedDateTime start, ZonedDateTime end) {
        double real = runSessionReadRepository.sumTodayDistance(
                userId,
                start.toOffsetDateTime(),
                end.toOffsetDateTime()
        ) / METERS_PER_KM;

        // 개발모드 켜져있고, 오늘 기록이 전혀 없으면 가짜 값 사용
        if (DEV_FAKE_TODAY_KM && real <= 0.0001) {
            return DEV_FAKE_KM_VALUE;
        }

        return real;
    }
}
