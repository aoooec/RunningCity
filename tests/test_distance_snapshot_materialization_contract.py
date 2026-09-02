from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
REPOSITORY = (
    ROOT
    / "Backend/src/main/java/com/runningcity/run/analysis/distance/DistanceSnapshotRepository.java"
)
MATERIALIZER = (
    ROOT
    / "Backend/src/main/java/com/runningcity/run/analysis/distance/DistanceSnapshotMaterializer.java"
)
CONTROLLER = ROOT / "Backend/src/main/java/com/runningcity/run/controller/RunController.java"


class DistanceSnapshotMaterializationContractTest(unittest.TestCase):
    def test_source_projection_is_single_fail_closed_left_join(self) -> None:
        source = REPOSITORY.read_text(encoding="utf-8")
        self.assertIn("LEFT JOIN run_route", source)
        self.assertIn("rs.type = 'NORMAL'", source)
        self.assertIn("rs.device_type = 'PHONE'", source)
        self.assertIn("rs.end_time IS NOT NULL", source)
        self.assertIn("rs.finish_payload_schema_version = 1", source)
        self.assertIn("rs.finish_payload_sha256 IS NOT NULL", source)
        self.assertNotIn("total_distance", source)
        self.assertNotIn("ingestion_route", source)

    def test_insert_is_first_winner_without_mutation(self) -> None:
        source = REPOSITORY.read_text(encoding="utf-8")
        self.assertIn("ON CONFLICT (", source)
        self.assertIn("DO NOTHING", source)
        self.assertIn("RETURNING *", source)
        self.assertNotIn("DO UPDATE", source)
        self.assertIn("findByIdentity", source)

    def test_materializer_uses_one_contract_and_compares_conflict_payload(self) -> None:
        source = MATERIALIZER.read_text(encoding="utf-8")
        self.assertIn('CONTRACT_VERSION = "RCV2-DISTANCE-SNAPSHOT-001"', source)
        self.assertIn("canonicalizer.canonicalize", source)
        self.assertIn("hasSamePayload", source)
        self.assertIn("CONFLICT_PAYLOAD_MISMATCH", source)
        self.assertIn("Propagation.REQUIRED", source)
        self.assertNotIn("Propagation.REQUIRES_NEW", source)

    def test_only_first_applied_requests_snapshot(self) -> None:
        source = CONTROLLER.read_text(encoding="utf-8")
        outcome = source.index("outcome == RunService.FinishSessionOutcome.FIRST_APPLIED")
        request = source.index(
            "distanceSnapshotRequestPort.afterFirstAppliedPhoneFinish", outcome
        )
        router = source.index("generationRouter.afterPhoneCompletion", outcome)
        self.assertLess(outcome, request)
        self.assertLess(request, router)


if __name__ == "__main__":
    unittest.main()
