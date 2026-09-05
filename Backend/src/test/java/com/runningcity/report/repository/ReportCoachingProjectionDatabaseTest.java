package com.runningcity.report.repository;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReportCoachingProjectionDatabaseTest {
    @Test
    void detailProjectionIsOwnerFinalizedAndLegacySafe() {
        JdbcClient jdbc = JdbcClient.create(dataSource());
        long owner = user(jdbc);
        long stranger = user(jdbc);
        long legacy = session(jdbc, owner, false, true);
        long selected = session(jdbc, owner, true, true);
        long open = session(jdbc, owner, false, false);
        ReportCoachingProjectionRepository repository =
                new ReportCoachingProjectionRepository(jdbc);

        assertNull(repository.findDetail(owner, legacy));
        var selectedProjection = repository.findDetail(owner, selected);
        assertEquals("NOT_APPLICABLE", selectedProjection.state());
        assertNull(selectedProjection.outcome());
        assertThrows(
                IncorrectResultSizeDataAccessException.class,
                () -> repository.findDetail(stranger, selected)
        );
        assertThrows(
                IncorrectResultSizeDataAccessException.class,
                () -> repository.findDetail(owner, open)
        );
        assertEquals(
                java.util.Set.of(),
                repository.findCoachingCompletedSessionIds(owner, List.of(legacy, selected))
        );
    }

    private DriverManagerDataSource dataSource() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        return new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
    }

    private long user(JdbcClient jdbc) {
        return jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                .param("email", "report-projection-" + UUID.randomUUID() + "@example.invalid")
                .query(Long.class)
                .single();
    }

    private long session(JdbcClient jdbc, long owner, boolean selected, boolean finalized) {
        return jdbc.sql("""
                INSERT INTO run_session (
                    user_id, type, device_type, start_time, end_time,
                    coaching_generation_lane, coaching_selection_policy_version,
                    coaching_selected_at, coaching_binding_contract_version
                ) VALUES (
                    :owner, 'NORMAL', 'PHONE', clock_timestamp() - INTERVAL '1 minute',
                    CASE WHEN :finalized THEN clock_timestamp() ELSE NULL END,
                    CASE WHEN :selected THEN 'COACHING_V1' ELSE NULL END,
                    CASE WHEN :selected THEN 'RCV2-COACHING-ADMISSION-001' ELSE NULL END,
                    CASE WHEN :selected THEN clock_timestamp() ELSE NULL END,
                    CASE WHEN :selected THEN 'RCV2-COACHING-SESSION-BINDING-001' ELSE NULL END
                ) RETURNING session_id
                """)
                .param("owner", owner)
                .param("selected", selected)
                .param("finalized", finalized)
                .query(Long.class)
                .single();
    }
}
