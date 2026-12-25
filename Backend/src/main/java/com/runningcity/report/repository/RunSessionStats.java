package com.runningcity.report.repository;

/**
 * 종료된 세션의 통계를 DB에서 한 번에 집계한 결과.
 * 세션 행(JSONB 포함)을 엔티티로 읽지 않기 위해 쓴다.
 * 세션이 없으면 sessionCount만 0이고 나머지는 null이다.
 */
public record RunSessionStats(
        Double totalDistance,
        Double maxDistance,
        Long paceSum,
        Integer minPace,
        Long sessionCount,
        Long paceCount,
        Long entryCount
) {
    /** 기존 루프와 같은 값: 0에서 시작해 더한 합계 */
    public double totalDist() {
        return totalDistance == null ? 0 : totalDistance;
    }

    /** 기존 루프와 같은 값: Math.max(0, 최댓값) */
    public double maxDist() {
        return maxDistance == null ? 0 : Math.max(0, maxDistance);
    }

    /**
     * 정수 페이스의 합 / 페이스가 기록된 세션 수.
     * 이전 루프는 세션 수로 나눴고, 페이스가 비어 있는 세션이 하나라도 있으면 널 참조로 실패했다.
     */
    public double avgPace() {
        long count = paceCount == null ? 0 : paceCount;
        if (count == 0 || paceSum == null) return 0;
        return (double) paceSum / count;
    }

    /**
     * 가장 빠른 페이스(초/km가 가장 작은 값). 페이스가 기록된 종료 세션이 없으면 0.
     * 이전 루프는 0에서 시작해 Math.min으로 줄여서, 페이스가 양수인 한 항상 0을 돌려줬다.
     * minPace는 쿼리에서 0보다 큰 페이스만 대상으로 구한다.
     */
    public double bestPace() {
        return minPace == null ? 0 : minPace;
    }

    public long totalEntryCnt() {
        return entryCount == null ? 0 : entryCount;
    }
}
