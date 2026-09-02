from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
MIGRATION = (
    ROOT
    / "Backend/src/main/resources/db/migration/V6__distance_snapshot_contract_activation.sql"
)


class DistanceSnapshotActivationSchemaContractTest(unittest.TestCase):
    def test_v6_is_a_minimal_schema_owned_activation_record(self) -> None:
        sql = MIGRATION.read_text(encoding="utf-8")
        self.assertIn("distance_snapshot_contract_activation", sql)
        self.assertIn("snapshot_contract_version VARCHAR(40) PRIMARY KEY", sql)
        self.assertIn("activated_at", sql)
        self.assertIn("DEFAULT CURRENT_TIMESTAMP", sql)
        self.assertIn("RCV2-DISTANCE-SNAPSHOT-001", sql)
        for forbidden in (
            "job",
            "outbox",
            "queue",
            "lease",
            "attempt",
            "flyway_schema_history",
            "run_session",
        ):
            self.assertNotIn(forbidden, sql.lower())

    def test_v6_rejects_activation_update_and_delete(self) -> None:
        sql = MIGRATION.read_text(encoding="utf-8")
        self.assertIn("BEFORE UPDATE OR DELETE", sql)
        self.assertIn("reject_distance_snapshot_activation_change", sql)
        self.assertNotIn("updated_at", sql)


if __name__ == "__main__":
    unittest.main()
