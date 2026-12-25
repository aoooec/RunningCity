// src/main/java/com/runningcity/mission/service/WeeklyMissionService.java
package com.runningcity.mission.service;

import com.runningcity.mission.dto.WeeklyMissionResponse;
import com.runningcity.mission.entity.WeeklyMission;
import com.runningcity.mission.repository.DailyMissionRepository;
import com.runningcity.mission.repository.WeeklyMissionRepository;
import com.runningcity.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;

@Service
@Transactional
@RequiredArgsConstructor
public class WeeklyMissionService {

    private static final int DEFAULT_TARGET_DAYS = 5; // 기본 목표 일수

    // ✅ 주간 보상 규칙 상수
    private static final long BASE_EXP_PER_DAY = 150;   // (완료 1회당) 150 EXP
    private static final long GOAL_BONUS_PER_DAY = 100; // (설정 목표 달성 시) 목표일수 × 100 EXP
    private static final long SEVEN_DAYS_BONUS = 1000;  // (7일 모두 달성 시) +1000 EXP

    private final WeeklyMissionRepository weeklyMissionRepository;
    private final DailyMissionRepository dailyMissionRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    /* ====== 시간 헬퍼 (KST) ====== */
    private ZonedDateTime nowSeoul() {
        return ZonedDateTime.now(clock).withZoneSameInstant(ZoneId.of("Asia/Seoul"));
    }
    private ZonedDateTime weekStartSeoul() {
        var now = nowSeoul();
        return now.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                  .toLocalDate()
                  .atStartOfDay(ZoneId.of("Asia/Seoul"));
    }
    /* ====== 조회 ====== */
    public WeeklyMissionResponse getThisWeek(Long userId) {
        var weekStart = weekStartSeoul();
        // 주의 끝은 시작에서 계산한다. 시각을 따로 읽으면 그 사이에 월요일 자정이 지날 때 범위가 2주가 된다.
        var weekEnd   = weekStart.plusWeeks(1);

        var mission = weeklyMissionRepository.findByUserIdAndWeekStart(userId, weekStart)
                .orElseGet(() -> {
                    // 첫 조회가 동시에 오면 둘 다 "없음"을 보고 여기로 온다. 먼저 넣은 쪽의 행만 남기고 다시 읽는다.
                    weeklyMissionRepository.insertIfAbsent(userId, weekStart, DEFAULT_TARGET_DAYS);
                    return weeklyMissionRepository.findByUserIdAndWeekStart(userId, weekStart)
                            .orElseThrow(() -> new IllegalStateException("weekly_mission row missing after insertIfAbsent"));
                });

        int completedDays = dailyMissionRepository
                .countByUserIdAndDateGreaterThanEqualAndDateLessThanAndCompletedTrue(
                        userId, weekStart, weekEnd);

        mission.setCompletedDays(completedDays);
        mission.setCompleted(completedDays >= mission.getTargetDays());

        var saved = weeklyMissionRepository.save(mission);
        return toResponse(saved, weekEnd);
    }

    /* ====== 보상 수령 ====== */
    public WeeklyMissionResponse claimThisWeek(Long userId) {
        var weekStart = weekStartSeoul();
        // 주의 끝은 시작에서 계산한다. 시각을 따로 읽으면 그 사이에 월요일 자정이 지날 때 범위가 2주가 된다.
        var weekEnd   = weekStart.plusWeeks(1);

        var mission = weeklyMissionRepository.findByUserIdAndWeekStart(userId, weekStart)
                .orElseThrow(() -> new IllegalArgumentException("주간 미션을 찾을 수 없습니다."));

        int completedDays = dailyMissionRepository
                .countByUserIdAndDateGreaterThanEqualAndDateLessThanAndCompletedTrue(
                        userId, weekStart, weekEnd);

        mission.setCompletedDays(completedDays);
        mission.setCompleted(completedDays >= mission.getTargetDays());

        if (!mission.isCompleted()) {
            throw new IllegalArgumentException("아직 주간 목표를 달성하지 못했습니다.");
        }
        // 읽어 온 claimed로 판단하지 않는다. "받지 않았으면 받음으로" 바꾸는 데 성공한 요청만 적립한다.
        if (weeklyMissionRepository.markClaimedIfUnclaimed(mission.getWeeklyMissionId()) == 0) {
            throw new IllegalArgumentException("이미 주간 보상을 수령했습니다.");
        }

        // 주간 보상 EXP 계산
        long totalExp = computeWeeklyRewardExp(completedDays, mission.getTargetDays());

        // 크레딧 전환(5%) — 일퀘와 동일 규칙: 총 EXP ÷ 20 (내림)
        long credit = totalExp / 20;

        // users 테이블 적립 (EXP, CREDIT)
        userRepository.addExpAndCredit(userId, totalExp, credit);

        mission.setClaimed(true);
        var saved = weeklyMissionRepository.save(mission);
        return toResponse(saved, weekEnd);
    }

    /** 주간 보상 EXP 계산식
     *  - 기본: 완료횟수 × 150
     *  - 목표 달성 보너스: (완료횟수 >= 목표일수) 이면 목표일수 × 100
     *  - 7일 보너스: 완료횟수 == 7 이면 +1000
     */
    private long computeWeeklyRewardExp(int completedDays, int targetDays) {
        if (completedDays < 0) completedDays = 0;
        if (targetDays < 0) targetDays = 0;

        long base = completedDays * BASE_EXP_PER_DAY;

        long goalBonus = (completedDays >= targetDays)
                ? (long) targetDays * GOAL_BONUS_PER_DAY
                : 0L;

        long sevenBonus = (completedDays >= 7) ? SEVEN_DAYS_BONUS : 0L;

        return base + goalBonus + sevenBonus;
    }

    /* ====== 변환 ====== */
    private WeeklyMissionResponse toResponse(WeeklyMission m, ZonedDateTime weekEnd) {
        int progress = (m.getTargetDays() > 0)
                ? Math.min(100, Math.round((m.getCompletedDays() * 100f) / m.getTargetDays()))
                : 0;

        return WeeklyMissionResponse.builder()
                .missionId(m.getWeeklyMissionId())
                .userId(m.getUserId())
                .weekStart(m.getWeekStart())
                .weekEnd(weekEnd)
                .targetDays(m.getTargetDays())
                .completedDays(m.getCompletedDays())
                .progressPercent(progress)
                .completed(m.isCompleted())
                .claimed(m.isClaimed())
                .createdAt(m.getCreatedAt())
                .updatedAt(m.getUpdatedAt())
                .build();
    }
}
