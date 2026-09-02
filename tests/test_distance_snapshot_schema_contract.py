from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
MIGRATION = (
    ROOT
    / "Backend/src/main/resources/db/migration/V5__run_distance_analysis_snapshot.sql"
)


class DistanceSnapshotSchemaContractTest(unittest.TestCase):
    def test_v5_has_one_version_axis_and_semantic_identity(self) -> None:
        sql = MIGRATION.read_text(encoding="utf-8")
        self.assertIn("snapshot_contract_version", sql)
        self.assertIn("RCV2-DISTANCE-SNAPSHOT-001", sql)
        self.assertIn("run_distance_snapshot_identity_uk UNIQUE", sql)
        self.assertNotIn("analysis_schema_version", sql)
        self.assertNotIn("calculator_version", sql)
        self.assertNotIn("quality_policy_version", sql)
        self.assertNotIn("distance_contract_version", sql)
        self.assertNotIn("ingestion_route", sql)

    def test_v5_freezes_actual_source_and_bounded_outcomes(self) -> None:
        sql = MIGRATION.read_text(encoding="utf-8")
        for token in (
            "source_run_type",
            "source_device_type",
            "source_finish_schema_version",
            "source_finish_sha256",
            "ROUTE_DERIVED",
            "METRES",
            "AVAILABLE",
            "MISSING",
            "INVALID",
            "SOURCE_MISSING",
            "NON_FINITE",
            "NEGATIVE",
            "OUT_OF_RANGE",
        ):
            self.assertIn(token, sql)

    def test_v5_is_update_immutable_but_keeps_session_delete_lifecycle(self) -> None:
        sql = MIGRATION.read_text(encoding="utf-8")
        self.assertIn("ON DELETE CASCADE", sql)
        self.assertIn("BEFORE UPDATE ON run_distance_analysis_snapshot", sql)
        self.assertNotIn("BEFORE DELETE ON run_distance_analysis_snapshot", sql)
        self.assertNotIn("updated_at", sql)


if __name__ == "__main__":
    unittest.main()
