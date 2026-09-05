package com.runningcity.run.repository;

import com.runningcity.run.dto.WatchUploadRequest;
import com.runningcity.run.dto.common.GpsPointLike;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class RunNativeRepository {

    private final NamedParameterJdbcTemplate jdbc;

    /** 모바일 시작: run_session INSERT → session_id 반환 */
    public long createSession(Long userId,
                              String type,
                              String deviceType,
                              Long baseId) {
        return createSession(userId, type, deviceType, baseId, null, null);
    }

    public long createSession(Long userId,
                              String type,
                              String deviceType,
                              Long baseId,
                              String coachingLane,
                              String coachingSelectionPolicyVersion) {

        var p = new MapSqlParameterSource()
                .addValue("uid", userId)
                .addValue("type", type)
                .addValue("device", deviceType)
                .addValue("baseId", baseId)
                .addValue("coachingLane", coachingLane)
                .addValue("coachingPolicy", coachingSelectionPolicyVersion);

        String sql = """
        INSERT INTO run_session (
            user_id, type, base_id, device_type,
            coaching_generation_lane, coaching_selection_policy_version,
            coaching_selected_at
        )
        VALUES (
            :uid, :type, :baseId, :device,
            :coachingLane, :coachingPolicy,
            CASE WHEN CAST(:coachingLane AS varchar) IS NULL
                 THEN NULL ELSE clock_timestamp() END
        )
        RETURNING session_id
        """;

        return jdbc.queryForObject(sql, p, Long.class);
    }

    public boolean lockOwner(long userId) {
        Integer value = jdbc.queryForObject(
                "SELECT 1 FROM users WHERE user_id = :uid FOR UPDATE",
                new MapSqlParameterSource("uid", userId),
                Integer.class
        );
        return value != null;
    }

    public boolean hasOpenSelectedSession(long userId) {
        Boolean value = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1
                    FROM run_session
                    WHERE user_id = :uid
                      AND coaching_generation_lane = 'COACHING_V1'
                      AND end_time IS NULL
                      AND coaching_cancelled_at IS NULL
                )
                """, new MapSqlParameterSource("uid", userId), Boolean.class);
        return Boolean.TRUE.equals(value);
    }

    public Long findActiveCoachingMissionId(long userId) {
        List<Long> values = jdbc.queryForList("""
                SELECT mission_id
                FROM run_coaching_mission
                WHERE owner_user_id = :uid AND status = 'ACTIVE'
                """, new MapSqlParameterSource("uid", userId), Long.class);
        return values.stream().findFirst().orElse(null);
    }

    public long createSelectedSession(
            long userId,
            String type,
            String deviceType,
            Long baseId,
            String coachingLane,
            String coachingSelectionPolicyVersion,
            Long missionAtStartId
    ) {
        var parameters = new MapSqlParameterSource()
                .addValue("uid", userId)
                .addValue("type", type)
                .addValue("device", deviceType)
                .addValue("baseId", baseId)
                .addValue("coachingLane", coachingLane)
                .addValue("coachingPolicy", coachingSelectionPolicyVersion)
                .addValue("missionAtStartId", missionAtStartId);
        return jdbc.queryForObject("""
                INSERT INTO run_session (
                    user_id, type, base_id, device_type,
                    coaching_generation_lane, coaching_selection_policy_version,
                    coaching_selected_at, coaching_mission_at_start_id,
                    coaching_binding_contract_version
                ) VALUES (
                    :uid, :type, :baseId, :device,
                    :coachingLane, :coachingPolicy, clock_timestamp(),
                    :missionAtStartId, 'RCV2-COACHING-SESSION-BINDING-001'
                )
                RETURNING session_id
                """, parameters, Long.class);
    }


    /** run_session upsert + summary/json 저장 → session_id 반환 */
    /** run_session upsert + summary/json 저장 → session_id 반환 */
    public long upsertSessionAndSummary(
            String clientSecretKey,
            Long userId,
            Instant startTime,
            Instant endTime,
            String type,
            String deviceType,
            Long baseId,
            Integer totalSteps,
            Double totalDistance,
            Integer totalCalories,
            Integer avgHeartRate,
            Integer duration,
            Integer avgCadence,
            Integer avgPace,
            Double elevation,
            String cadenceJson,
            String hrJson
    ) {
        // null-safe timestamptz 변환
        OffsetDateTime st = (startTime == null) ? null : OffsetDateTime.ofInstant(startTime, ZoneOffset.UTC);
        OffsetDateTime et = (endTime   == null) ? null : OffsetDateTime.ofInstant(endTime,   ZoneOffset.UTC);

        var p = new MapSqlParameterSource()
                .addValue("clientKey", clientSecretKey)
                .addValue("uid", userId)
                .addValue("st", st)
                .addValue("et", et)
                .addValue("type", type)
                .addValue("device", deviceType)
                .addValue("baseId", baseId)
                .addValue("steps", totalSteps)
                .addValue("dist", totalDistance)
                .addValue("cal", totalCalories)
                .addValue("ahr", avgHeartRate)
                .addValue("dur", duration)
                .addValue("cad", avgCadence)
                .addValue("pace", avgPace)
                .addValue("elev", elevation)
                // JSON 파라미터는 타입 명시 (NULL이어도 OK)
                .addValue("cadJson", cadenceJson, java.sql.Types.OTHER)
                .addValue("hrJson",  hrJson,      java.sql.Types.OTHER);

            String sql = """
            INSERT INTO run_session (
                user_id, client_secret_key, type, base_id, device_type,
                start_time, end_time,
                total_steps, total_distance, total_calories, avg_heart_rate,
                duration, avg_cadence, avg_pace, elevation,
                cadence_records, heart_rate_records
            )
            VALUES (
                :uid, :clientKey, :type, :baseId, :device,
                :st, :et,
                :steps, :dist, :cal, :ahr,
                :dur, :cad, :pace, :elev,
                :cadJson::jsonb, :hrJson::jsonb
            )
            ON CONFLICT (user_id, client_secret_key)
            DO UPDATE SET
                -- start_time: 더 이르면 교체 (NULL도 허용)
                start_time = CASE
                               WHEN EXCLUDED.start_time IS NOT NULL
                                    AND (run_session.start_time IS NULL OR EXCLUDED.start_time < run_session.start_time)
                                 THEN EXCLUDED.start_time
                               ELSE run_session.start_time
                             END,
                -- end_time: 체크 제약(end_time >= start_time) 안 깨지게 보정
                end_time = GREATEST(
                             EXCLUDED.end_time,
                             COALESCE(run_session.start_time, EXCLUDED.start_time)
                           ),
                type = EXCLUDED.type,
                base_id = EXCLUDED.base_id,
                device_type = EXCLUDED.device_type,
                total_steps = EXCLUDED.total_steps,
                total_distance = EXCLUDED.total_distance,
                total_calories = EXCLUDED.total_calories,
                avg_heart_rate = EXCLUDED.avg_heart_rate,
                duration = EXCLUDED.duration,
                avg_cadence = EXCLUDED.avg_cadence,
                avg_pace = EXCLUDED.avg_pace,
                elevation = EXCLUDED.elevation,
                cadence_records = EXCLUDED.cadence_records,
                heart_rate_records = EXCLUDED.heart_rate_records
            RETURNING session_id
        """;

        return jdbc.queryForObject(sql, p, Long.class);
    }


    /** gps_points 대량 멱등 삽입 (4326 → 5179 PointZ) — 공통 GpsPointLike 사용 */
    public int[] batchInsertPoints(long sid, java.util.Collection<? extends GpsPointLike> points) {
        if (points == null || points.isEmpty()) {
            return new int[0];
        }

        String sql = """
        INSERT INTO gps_points (session_id, seq, created_at, geom, speed)
        VALUES (
            :sid, :seq, :ts,
            ST_Transform(ST_SetSRID(ST_MakePoint(:lon, :lat, :alt), 4326), 5179),
            :spd
        )
        ON CONFLICT (session_id, seq) DO NOTHING
        """;

        var batch = new java.util.ArrayList<org.springframework.jdbc.core.namedparam.MapSqlParameterSource>(points.size());
        for (var p : points) {
            Double alt = p.getAltitude() == null ? 0.0 : p.getAltitude();
            batch.add(new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                    .addValue("sid", sid)
                    .addValue("seq", p.getSeq())
                    // epoch millis -> Instant -> OffsetDateTime(UTC)로 변환 (timestamptz 안전)
                    .addValue("ts", java.time.OffsetDateTime.ofInstant(
                            java.time.Instant.ofEpochMilli(p.getCreatedAt()), java.time.ZoneOffset.UTC))
                    .addValue("lon", p.getLongitude())
                    .addValue("lat", p.getLatitude())
                    .addValue("alt", alt)
                    .addValue("spd", p.getSpeed()));
        }
        return jdbc.batchUpdate(sql, batch.toArray(org.springframework.jdbc.core.namedparam.MapSqlParameterSource[]::new));
    }


    /** 경로 라인/단순화/길이 upsert (INSERT 기본값/UPDATE 트리거 사용) */
    public boolean upsertRouteAndLength(long sid, double simplifyTolMeters) {
        var p = new MapSqlParameterSource()
                .addValue("sid", sid)
                .addValue("tol", simplifyTolMeters);

        String sql = """
            WITH pts AS (
              SELECT geom FROM gps_points
              WHERE session_id = :sid
              ORDER BY seq
            ),
            npts AS ( SELECT COUNT(*) AS n FROM pts ),
            line_raw AS (
              SELECT CASE WHEN (SELECT n FROM npts) >= 2
                     THEN ST_MakeLine(geom) ELSE NULL END AS g
              FROM pts LIMIT 1
            ),
            cleaned AS (
              SELECT CASE WHEN g IS NOT NULL THEN ST_RemoveRepeatedPoints(g, 0.5) END AS g
              FROM line_raw
            ),
            simplified AS (
              SELECT CASE WHEN g IS NOT NULL THEN ST_SimplifyVW(g, :tol) END AS g
              FROM cleaned
            ),
            lens AS (
              SELECT CASE WHEN (SELECT g FROM cleaned) IS NOT NULL
                     THEN ST_Length((SELECT g FROM cleaned)) END AS len
            )
            INSERT INTO run_route (session_id, route_geom, route_geom_simple, length_m)
            SELECT :sid, (SELECT g FROM cleaned), (SELECT g FROM simplified), (SELECT len FROM lens)
            ON CONFLICT (session_id) DO UPDATE SET
              route_geom = EXCLUDED.route_geom,
              route_geom_simple = EXCLUDED.route_geom_simple,
              length_m = EXCLUDED.length_m
        """;

        int n = jdbc.update(sql, p);
        return n > 0;
    }



    public enum FinishPersistenceOutcome {
        NOT_FOUND,
        FIRST_APPLIED,
        IDEMPOTENT_RETRY,
        CONFLICT
    }

    /** Finish: owner session을 잠그고 최초 확정/동일 재시도/충돌을 원자적으로 판정한다. */
    public FinishPersistenceOutcome finishUpdateSession(
            long sid,
            long uid,
            Instant startTime,
            Instant endTime,
            Integer totalSteps, Double totalDistance, Integer totalCalories,
            Integer avgHeartRate, Integer duration, Integer avgCadence, Integer avgPace, Double elevation,
            String cadenceJson, String hrJson,
            String clientKey,
            short finishSchemaVersion,
            String finishSha256
    ) {
        // null-safe timestamptz 변환
        OffsetDateTime st = (startTime == null) ? null : OffsetDateTime.ofInstant(startTime, ZoneOffset.UTC);
        OffsetDateTime et = (endTime   == null) ? null : OffsetDateTime.ofInstant(endTime,   ZoneOffset.UTC);

        var p = new MapSqlParameterSource()
                .addValue("sid", sid)
                .addValue("uid", uid)
                .addValue("st", st)
                .addValue("et", et)
                .addValue("steps", totalSteps)
                .addValue("dist", totalDistance)
                .addValue("cal", totalCalories)
                .addValue("ahr", avgHeartRate)
                .addValue("dur", duration)
                .addValue("cad", avgCadence)
                .addValue("pace", avgPace)
                .addValue("elev", elevation)
                // JSON 파라미터는 Types.OTHER로 명시 (null 허용)
                .addValue("cadJson",     cadenceJson, java.sql.Types.OTHER)
                .addValue("hrJson",      hrJson,      java.sql.Types.OTHER)
                .addValue("clientKey",   clientKey, java.sql.Types.VARCHAR)
                .addValue("finishVersion", finishSchemaVersion)
                .addValue("finishSha256", finishSha256);

        String sql = """
        WITH owner_lock AS MATERIALIZED (
          SELECT user_id FROM users WHERE user_id = :uid FOR UPDATE
        ), locked AS MATERIALIZED (
          SELECT rs.end_time, rs.finish_payload_schema_version,
                 rs.finish_payload_sha256
          FROM run_session rs, owner_lock
          WHERE rs.session_id = :sid AND rs.user_id = :uid
          FOR UPDATE
        ),
        upd AS (
          UPDATE run_session rs
          SET
            start_time          = :st,
            end_time            = :et,
            total_steps        = :steps,
            total_distance     = :dist,
            total_calories     = :cal,
            avg_heart_rate     = :ahr,
            duration           = :dur,
            avg_cadence        = :cad,
            avg_pace           = :pace,
            elevation          = :elev,
            cadence_records    = :cadJson::jsonb,
            heart_rate_records = :hrJson::jsonb,
            client_secret_key  = CASE
                                   WHEN :clientKey IS NOT NULL AND rs.client_secret_key IS NULL
                                     THEN :clientKey
                                   ELSE rs.client_secret_key
                                 END,
            finish_payload_schema_version = :finishVersion,
            finish_payload_sha256 = :finishSha256
          WHERE rs.session_id = :sid AND rs.user_id = :uid
            AND rs.coaching_cancelled_at IS NULL
            AND EXISTS (
              SELECT 1 FROM locked WHERE end_time IS NULL
            )
          RETURNING 1
        )
        SELECT CASE
          WHEN NOT EXISTS (SELECT 1 FROM locked) THEN 'NOT_FOUND'
          WHEN EXISTS (SELECT 1 FROM upd) THEN 'FIRST_APPLIED'
          WHEN EXISTS (
            SELECT 1 FROM locked
            WHERE finish_payload_schema_version = :finishVersion
              AND finish_payload_sha256 = :finishSha256
          ) THEN 'IDEMPOTENT_RETRY'
          ELSE 'CONFLICT'
        END AS outcome
    """;

        String outcome = jdbc.queryForObject(sql, p, String.class);
        return outcome == null
                ? FinishPersistenceOutcome.NOT_FOUND
                : FinishPersistenceOutcome.valueOf(outcome);
    }

}
