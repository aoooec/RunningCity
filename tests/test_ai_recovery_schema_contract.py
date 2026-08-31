import hashlib
from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
MIGRATION = (
    ROOT
    / "Backend/src/main/resources/db/migration/V2__ai_generation_recovery_spine.sql"
)
HARDENING = (
    ROOT
    / "Backend/src/main/resources/db/migration/V3__harden_ai_generation_input_links.sql"
)
V2_SHA256 = "2f42d01893691997f00c75f6dc5f20111402efd780dfe5d368398b45f3b05245"


class AiRecoverySchemaContractTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.sql = MIGRATION.read_text(encoding="utf-8")
        cls.hardening = HARDENING.read_text(encoding="utf-8")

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

    def test_hardening_is_forward_only_and_keeps_v2_immutable(self) -> None:
        self.assertEqual(
            hashlib.sha256(MIGRATION.read_bytes()).hexdigest(),
            V2_SHA256,
        )
        self.assertIn("ALTER COLUMN input_id DROP NOT NULL", self.hardening)
        self.assertNotIn("UPDATE ai_generation_", self.hardening)
        self.assertNotIn("DELETE FROM ai_generation_", self.hardening)

    def test_only_waiting_jobs_may_lack_an_input(self) -> None:
        self.assertIn(
            "state = 'WAITING_FOR_INPUTS' AND input_id IS NULL",
            self.hardening,
        )
        self.assertIn(
            "state <> 'WAITING_FOR_INPUTS' AND input_id IS NOT NULL",
            self.hardening,
        )

        def valid(state: str, input_id: int | None) -> bool:
            return (
                state == "WAITING_FOR_INPUTS" and input_id is None
            ) or (
                state != "WAITING_FOR_INPUTS" and input_id is not None
            )

        self.assertTrue(valid("WAITING_FOR_INPUTS", None))
        self.assertFalse(valid("WAITING_FOR_INPUTS", 1))
        for state in (
            "PENDING",
            "PROCESSING",
            "SUCCEEDED",
            "FAILED_RETRYABLE",
            "FAILED_FINAL",
        ):
            self.assertFalse(valid(state, None), state)
            self.assertTrue(valid(state, 1), state)

    def test_job_input_link_is_owner_and_session_consistent(self) -> None:
        self.assertIn(
            "UNIQUE (input_id, user_id, session_id)",
            self.hardening,
        )
        self.assertIn(
            "FOREIGN KEY (input_id, user_id, session_id)",
            self.hardening,
        )
        self.assertIn(
            "REFERENCES ai_generation_input (input_id, user_id, session_id)",
            self.hardening,
        )

    def test_attempt_is_bound_to_job_input_and_exact_trace(self) -> None:
        for required in (
            "UNIQUE (job_id, input_id)",
            "FOREIGN KEY (job_id, input_id)",
            "REFERENCES ai_generation_job (job_id, input_id)",
            "UNIQUE (input_id, schema_version, canonical_sha256)",
            "FOREIGN KEY (input_id, input_schema_version, input_sha256)",
            "input_id, schema_version, canonical_sha256",
        ):
            self.assertIn(required, self.hardening)


if __name__ == "__main__":
    unittest.main()
