from pathlib import Path
import subprocess
import unittest


ROOT = Path(__file__).resolve().parents[1]
RUNNER = ROOT / "tools/distance_snapshot_recovery_contract.py"


class DistanceSnapshotRecoveryContractStaticTest(unittest.TestCase):
    def test_raw_output_is_ignored_and_execution_is_exact_clean_commit(self) -> None:
        ignored = subprocess.run(
            [
                "git", "check-ignore",
                ".evidence/raw/RCV2-DISTANCE-SNAPSHOT-RECOVERY-001/probe",
            ],
            cwd=ROOT,
            stdout=subprocess.PIPE,
            text=True,
        )
        self.assertEqual(0, ignored.returncode)
        source = RUNNER.read_text(encoding="utf-8")
        self.assertIn('run(["git", "status", "--porcelain"])', source)
        self.assertIn('["git", "archive", "--format=tar", commit]', source)
        self.assertIn('run(["git", "rev-parse", "HEAD^{tree}"])', source)

    def test_runner_uses_pinned_local_images_and_proven_host_network(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        self.assertEqual(3, source.count("sha256:"))
        self.assertIn('["docker", "image", "inspect", image]', source)
        self.assertIn('"--pull=never"', source)
        self.assertNotIn('"pull"', source)
        self.assertIn('["docker", "network", "create", network]', source)
        self.assertNotIn('"--internal"', source)
        self.assertIn('"127.0.0.1::5432"', source)
        self.assertIn('"127.0.0.1::6379"', source)

    def test_result_records_exact_sanitized_environment_topology(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        self.assertIn('"postgis_image": POSTGIS_IMAGE', source)
        self.assertIn('"flyway_image": FLYWAY_IMAGE', source)
        self.assertIn('"redis_image": REDIS_IMAGE', source)
        self.assertIn('"host_bindings_loopback_only": True', source)
        self.assertIn('"docker_network_internal": False', source)
        self.assertIn('"external_provider_used": False', source)
        self.assertNotIn('"loopback_only":', source)
        self.assertIn('"GMS_BASE_URL": "http://127.0.0.1:9"', source)

    def test_process_kill_occurs_during_reviewable_locked_insert(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        self.assertIn("LOCK TABLE run_distance_analysis_snapshot IN SHARE MODE", source)
        self.assertIn("WORKER_NOT_BLOCKED_DURING_INSERT", source)
        self.assertIn("stop_process(backend1, signal.SIGKILL)", source)
        self.assertIn("EXACT_JVM_KILL_NOT_CONFIRMED", source)
        self.assertIn("snapshots_after_kill != 0", source)
        self.assertIn("RESTART_DID_NOT_RECOVER_SNAPSHOT", source)
        self.assertIn("RESTART_CREATED_DUPLICATE_SNAPSHOT", source)

    def test_result_claim_is_convergence_not_exactly_once(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        self.assertIn(
            "AT_MOST_ONE_PERSISTED_NOT_EXACTLY_ONCE_EXECUTION",
            source,
        )
        self.assertNotIn('"claim_boundary": "EXACTLY_ONCE"', source)
        self.assertIn('"source_after_kill": source_after_kill', source)
        self.assertIn('"snapshots_after_kill": snapshots_after_kill', source)

    def test_runtime_logs_and_failure_output_are_sanitized(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        self.assertIn("REDACTIONS.update", source)
        self.assertIn("FORBIDDEN_RUNTIME_VALUE_IN_LOG", source)
        self.assertIn("sanitize(completed.stdout[-500:])", source)
        self.assertNotIn("traceback", source.lower())
        self.assertNotIn("print(exception", source)

    def test_cleanup_targets_only_named_resources_and_verifies_absence(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        self.assertIn('["docker", "rm", "-f", name]', source)
        self.assertIn('["docker", "inspect", name]', source)
        self.assertIn('["docker", "network", "rm", name]', source)
        self.assertIn('["docker", "network", "inspect", name]', source)
        self.assertIn('"database_removed"', source)
        self.assertIn('"redis_removed"', source)
        self.assertIn('"network_removed"', source)
        self.assertNotIn("docker system prune", source)


if __name__ == "__main__":
    unittest.main()
