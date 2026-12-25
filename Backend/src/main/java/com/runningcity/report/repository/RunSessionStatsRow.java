package com.runningcity.report.repository;

/** 여러 사용자의 종료 세션 통계를 한 번에 집계한 결과의 한 줄. */
public record RunSessionStatsRow(
        Long userId,
        Double totalDistance,
        Double maxDistance,
        Long paceSum,
        Integer minPace,
        Long sessionCount,
        Long paceCount,
        Long entryCount
) {
    public RunSessionStats toStats() {
        return new RunSessionStats(totalDistance, maxDistance, paceSum, minPace, sessionCount, paceCount, entryCount);
    }
}
