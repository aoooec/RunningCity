package com.runningcity.report.repository;

import com.runningcity.run.entity.RunSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RunSessionRepository extends JpaRepository<RunSession, Long> {

//    @Query(
//            value = """
//        SELECT * FROM run_session
//        WHERE user_id = :userId
//        AND end_time IS NOT NULL
//        """,
//            nativeQuery = true
//    )
    List<RunSession> findAllByUserIdAndEndTimeIsNotNull(Long userId);

    /**
     * 종료된 세션의 합계·최대·페이스 합·최소 페이스·건수를 SQL 한 번으로 집계한다.
     * findAllByUserIdAndEndTimeIsNotNull로 전체 행을 읽어 자바에서 더하던 것을 대체한다.
     */
    @Query("""
            select new com.runningcity.report.repository.RunSessionStats(
                sum(s.totalDistance),
                max(s.totalDistance),
                sum(s.avgPace),
                min(s.avgPace),
                count(s),
                sum(case when s.type = 'ENTRY' then 1L else 0L end)
            )
            from RunSession s
            where s.userId = :userId and s.endTime is not null
            """)
    RunSessionStats aggregateFinishedByUserId(@Param("userId") Long userId);

    /**
     * aggregateFinishedByUserId의 여러 사용자 판. 종료 세션이 없는 사용자는 줄이 없다.
     */
    @Query("""
            select new com.runningcity.report.repository.RunSessionStatsRow(
                s.userId,
                sum(s.totalDistance),
                max(s.totalDistance),
                sum(s.avgPace),
                min(s.avgPace),
                count(s),
                sum(case when s.type = 'ENTRY' then 1L else 0L end)
            )
            from RunSession s
            where s.userId in :userIds and s.endTime is not null
            group by s.userId
            """)
    List<RunSessionStatsRow> aggregateFinishedByUserIdIn(@Param("userIds") List<Long> userIds);
}
