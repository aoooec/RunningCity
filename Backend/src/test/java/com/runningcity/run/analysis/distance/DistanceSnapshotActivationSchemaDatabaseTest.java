package com.runningcity.run.analysis.distance;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DistanceSnapshotActivationSchemaDatabaseTest {

    @Test
    void migrationCreatesOneDatabaseTimedActivationRecord() {
        JdbcClient jdbc = jdbc();

        assertEquals(1L, jdbc.sql("""
                SELECT count(*) FROM distance_snapshot_contract_activation
                """).query(Long.class).single());
        assertEquals(
                DistanceSnapshotMaterializer.CONTRACT_VERSION,
                jdbc.sql("""
                        SELECT snapshot_contract_version
                        FROM distance_snapshot_contract_activation
                        """).query(String.class).single()
        );
        assertNotNull(jdbc.sql("""
                SELECT activated_at FROM distance_snapshot_contract_activation
                """).query(OffsetDateTime.class).single());
    }

    @Test
    void activationRecordRejectsUpdateDeleteAndUnknownContract() {
        JdbcClient jdbc = jdbc();

        assertThrows(DataAccessException.class, () -> jdbc.sql("""
                UPDATE distance_snapshot_contract_activation
                SET activated_at = CURRENT_TIMESTAMP
                WHERE snapshot_contract_version = 'RCV2-DISTANCE-SNAPSHOT-001'
                """).update());
        assertThrows(DataAccessException.class, () -> jdbc.sql("""
                DELETE FROM distance_snapshot_contract_activation
                WHERE snapshot_contract_version = 'RCV2-DISTANCE-SNAPSHOT-001'
                """).update());
        assertThrows(DataAccessException.class, () -> jdbc.sql("""
                INSERT INTO distance_snapshot_contract_activation (
                    snapshot_contract_version
                ) VALUES ('RCV2-DISTANCE-SNAPSHOT-999')
                """).update());

        assertEquals(1L, jdbc.sql("""
                SELECT count(*) FROM distance_snapshot_contract_activation
                """).query(Long.class).single());
    }

    private JdbcClient jdbc() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
        return JdbcClient.create(dataSource);
    }
}
