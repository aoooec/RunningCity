from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
MIGRATION = (
    ROOT
    / "Backend/src/main/resources/db/migration/V2__ai_generation_recovery_spine.sql"
)


class AiRecoverySchemaContractTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.sql = MIGRATION.read_text(encoding="utf-8")

    def test_schema_has_input_job_attempt_and_idempotency_keys(self) -> None:
        for table in (
            "CREATE TABLE ai_generation_input",
            "CREATE TABLE ai_generation_job",
            "CREATE TABLE ai_generation_attempt",
        ):
            self.assertIn(table, self.sql)
        self.assertIn("UNIQUE (session_id, input_kind)", self.sql)
        self.assertIn("UNIQUE (session_id, job_type)", self.sql)
        self.assertIn("UNIQUE (job_id, attempt_no)", self.sql)

    def test_schema_freezes_six_states_and_one_call_per_attempt(self) -> None:
        for state in (
            "WAITING_FOR_INPUTS",
            "PENDING",
            "PROCESSING",
            "SUCCEEDED",
            "FAILED_RETRYABLE",
            "FAILED_FINAL",
        ):
            self.assertIn(f"'{state}'", self.sql)
        self.assertIn("provider_call_count IN (0, 1)", self.sql)
        self.assertIn("state = 'PROCESSING'", self.sql)
        self.assertIn("lease_expires_at IS NOT NULL", self.sql)

    def test_payload_key_check_is_closed_and_excludes_sensitive_shapes(self) -> None:
        allowed = (
            "total_distance_m",
            "duration_s",
            "avg_pace_s_per_km",
            "avg_heart_rate_bpm",
            "elevation_gain_m",
            "fitness_level",
            "target_distance_km",
            "resting_heart_rate_bpm",
        )
        for key in allowed:
            self.assertEqual(self.sql.count(f"'{key}'"), 2)
        for forbidden in (
            "gps_points",
            "route_geom",
            "cadence_records",
            "heart_rate_records",
            "client_secret_key",
            "system_prompt",
            "user_prompt",
            "provider_response",
        ):
            self.assertNotIn(forbidden, self.sql)


if __name__ == "__main__":
    unittest.main()
