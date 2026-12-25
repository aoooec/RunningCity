package com.runningcity.support;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 실제 PostgreSQL(PostGIS)에 프로젝트 스키마(runningcity.sql)를 올려서 돌리는 테스트의 공통 부모.
 *
 * - 컨테이너는 테스트 JVM에서 한 번만 띄워 모든 테스트 클래스가 같이 쓴다.
 * - 유니크 제약과 ON CONFLICT, 동시 요청을 확인해야 해서 H2 같은 대체 DB를 쓰지 않는다.
 * - 테스트 메서드를 트랜잭션으로 감싸지 않는다. 여러 스레드가 각자 커밋해야 경합이 재현된다.
 *   대신 테스트마다 겹치지 않는 사용자 ID를 쓴다(nextUserId).
 */
@DataJpaTest(properties = {
        "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF",
        "logging.level.com.runningcity=INFO",
        "logging.level.org.springframework.web=INFO"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public abstract class PostgresIntegrationTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.5").asCompatibleSubstituteFor("postgres"))
            // postgis 이미지의 초기화 스크립트(10_postgis.sh) 뒤에 실행되도록 번호를 준다.
            .withCopyFileToContainer(
                    MountableFile.forClasspathResource("runningcity.sql"),
                    "/docker-entrypoint-initdb.d/20_runningcity.sql");

    static {
        POSTGRES.start();
    }

    /** 같은 컨테이너를 쓰려는 다른 종류의 테스트(앱 전체 기동 등)를 위한 접근자. */
    public static PostgreSQLContainer<?> postgres() {
        return POSTGRES;
    }

    private static final AtomicLong USER_ID = new AtomicLong(1_000);

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    protected JdbcTemplate jdbc;

    /** 테스트끼리 겹치지 않는 사용자를 하나 만들고 ID를 돌려준다. */
    protected long newUser(int level) {
        long id = USER_ID.incrementAndGet();
        jdbc.update("""
                INSERT INTO users (user_id, email, nickname, user_code, has_completed_onboarding,
                                   level, total_exp, total_credit, is_active, created_at)
                OVERRIDING SYSTEM VALUE
                VALUES (?, ?, ?, ?, TRUE, ?, 0, 0, TRUE, now())
                """, id, "test-" + id + "@example.invalid", "tester" + id, "T" + id, level);
        return id;
    }

    /** 종료된(또는 endTime이 null이면 진행 중인) 세션 하나를 넣는다. */
    protected void newSession(long userId, String type, double distance, int avgPace, boolean finished) {
        jdbc.update("""
                INSERT INTO run_session (user_id, type, device_type, start_time, end_time,
                                         total_steps, total_distance, total_calories, avg_heart_rate,
                                         duration, avg_cadence, avg_pace, elevation,
                                         cadence_records, heart_rate_records)
                VALUES (?, ?, 'PHONE', now() - interval '2 hours',
                        CASE WHEN ? THEN now() - interval '1 hour' ELSE NULL END,
                        1000, ?, 50, 130, 3600, 160, ?, 10,
                        '[{"seq":1,"cadence":160}]'::jsonb, '[{"seq":1,"heartRate":130}]'::jsonb)
                """, userId, type, finished, distance, avgPace);
    }
}
