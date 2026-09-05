package com.runningcity.report.coaching.activation;

import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoachingActivationDatabaseTest {
    @Test
    void laneIsInsertOnlyOwnerScopedAndLegacyCompatible() {
        JdbcClient jdbc = jdbc();
        long owner = user(jdbc);
        long stranger = user(jdbc);
        long legacy = jdbc.sql("""
                INSERT INTO run_session (
                    user_id, type, device_type, start_time, end_time
                ) VALUES (:owner, 'NORMAL', 'PHONE',
                          CURRENT_TIMESTAMP - INTERVAL '1 minute', CURRENT_TIMESTAMP)
                RETURNING session_id
                """).param("owner", owner).query(Long.class).single();
        long selected = jdbc.sql("""
                INSERT INTO run_session (
                    user_id, type, device_type, start_time, end_time,
                    coaching_generation_lane,
                    coaching_selection_policy_version,
                    coaching_selected_at
                ) VALUES (:owner, 'NORMAL', 'PHONE',
                          CURRENT_TIMESTAMP - INTERVAL '1 minute', CURRENT_TIMESTAMP,
                          'COACHING_V1', 'RCV2-COACHING-ADMISSION-001',
                          CURRENT_TIMESTAMP)
                RETURNING session_id
                """).param("owner", owner).query(Long.class).single();
        CoachingSessionLaneRepository repository = new CoachingSessionLaneRepository(jdbc);
        CoachingSessionLaneService service = new CoachingSessionLaneService(repository);

        assertEquals(
                CoachingSessionLaneRepository.GenerationLane.LEGACY,
                service.requireOwnedFinalized(owner, legacy)
        );
        assertEquals(
                CoachingSessionLaneRepository.GenerationLane.COACHING_V1,
                service.requireOwnedFinalized(owner, selected)
        );
        assertTrue(service.isCoaching(selected));
        assertFalse(service.isCoaching(legacy));
        BaseException hidden = assertThrows(
                BaseException.class,
                () -> service.requireOwnedFinalized(stranger, selected)
        );
        assertEquals(CommonResponseCode.NOT_FOUND, hidden.getResponseCode());

        assertThrows(DataAccessException.class, () -> jdbc.sql("""
                UPDATE run_session
                SET coaching_generation_lane = NULL,
                    coaching_selection_policy_version = NULL,
                    coaching_selected_at = NULL
                WHERE session_id = :session
                """).param("session", selected).update());
        assertThrows(DataAccessException.class, () -> jdbc.sql("""
                INSERT INTO run_session (
                    user_id, type, device_type, coaching_generation_lane,
                    coaching_selection_policy_version, coaching_selected_at
                ) VALUES (:owner, 'NORMAL', 'WATCH', 'COACHING_V1',
                          'RCV2-COACHING-ADMISSION-001', CURRENT_TIMESTAMP)
                """).param("owner", owner).update());
    }

    private JdbcClient jdbc() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        return JdbcClient.create(new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        ));
    }

    private long user(JdbcClient jdbc) {
        return jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                .param("email", "activation-" + UUID.randomUUID() + "@example.invalid")
                .query(Long.class)
                .single();
    }
}
