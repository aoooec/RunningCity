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
RECONCILER = (
    ROOT
    / "Backend/src/main/java/com/runningcity/run/analysis/distance/DistanceSnapshotReconciler.java"
)
SCHEDULER = (
    ROOT
    / "Backend/src/main/java/com/runningcity/run/analysis/distance/DistanceSnapshotReconciliationScheduler.java"
)


class DistanceSnapshotReconciliationContractTest(unittest.TestCase):
    def test_candidate_is_activation_bounded_locked_and_single(self) -> None:
        source = REPOSITORY.read_text(encoding="utf-8")
        self.assertIn("distance_snapshot_contract_activation", source)
        self.assertIn("rs.updated_at >= activation.activated_at", source)
        self.assertIn("NOT EXISTS", source)
        self.assertIn("LIMIT 1", source)
        self.assertIn("FOR UPDATE OF rs SKIP LOCKED", source)
        self.assertNotIn("flyway_schema_history", source)

    def test_materializer_required_boundary_serves_both_callers(self) -> None:
        source = MATERIALIZER.read_text(encoding="utf-8")
        self.assertIn("Propagation.REQUIRED", source)
        self.assertIn("materialize(long sessionId)", source)
        self.assertIn("materializeClaimed(DistanceSnapshotSource source)", source)
        self.assertNotIn("Propagation.REQUIRES_NEW", source)

    def test_reconciler_is_one_short_database_transaction(self) -> None:
        source = RECONCILER.read_text(encoding="utf-8")
        self.assertIn("@Transactional", source)
        self.assertIn("claimNextMissingAfterActivation", source)
        self.assertIn("materializeClaimed", source)
        for forbidden in ("Job", "Outbox", "Queue", "Lease", "Attempt"):
            self.assertNotIn(forbidden, source)

    def test_scheduler_is_configurable_bounded_and_sanitized(self) -> None:
        source = SCHEDULER.read_text(encoding="utf-8")
        self.assertIn("@Scheduled", source)
        self.assertIn("poll-interval:30000", source)
        self.assertIn("initial-delay:30000", source)
        self.assertEqual(1, source.count("reconciler.reconcileOne()"))
        for forbidden in (
            "sessionId",
            "userId",
            "finishSha",
            "routeLength",
            "exception.getMessage",
            "log.error(\"{}\"",
        ):
            self.assertNotIn(forbidden, source)


if __name__ == "__main__":
    unittest.main()
