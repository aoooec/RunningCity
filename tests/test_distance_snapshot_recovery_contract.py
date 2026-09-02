from pathlib import Path
import subprocess
import unittest


ROOT = Path(__file__).resolve().parents[1]
RUNNER = ROOT / "tools/distance_snapshot_recovery_contract_v2.py"
FAILED_RUNNER = ROOT / "tools/distance_snapshot_recovery_contract.py"


class DistanceSnapshotRecoveryContractStaticTest(unittest.TestCase):
    def test_raw_output_is_ignored_and_execution_is_exact_clean_commit(self) -> None:
        ignored = subprocess.run(
            [
                "git", "check-ignore",
                ".evidence/raw/RCV2-DISTANCE-SNAPSHOT-RECOVERY-002/probe",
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
        self.assertIn('CONTRACT = "RCV2-DISTANCE-SNAPSHOT-RECOVERY-002"', source)
        self.assertFalse(FAILED_RUNNER.exists())

    def test_one_shot_guard_precedes_raw_creation_and_smoke_never_consumes_it(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        guard = source.index("if RAW_ROOT.exists():", source.index("def run_one_shot"))
        create = source.index("run_directory.mkdir", guard)
        self.assertLess(guard, create)
        self.assertIn("RAW_002_ROOT_EXISTS", source)
        self.assertIn("not RAW_ROOT.exists()", source)
        self.assertIn('sys.argv[1:] == ["--startup-smoke"]', source)
        smoke = source[source.index("def run_startup_smoke"):source.index("def main")]
        self.assertIn("reap_process(backend, allow_sigkill=False)", smoke)
        self.assertNotIn("signal.SIGKILL", smoke)

    def test_runtime_is_exact_production_boot_jar_without_test_adapter(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        self.assertIn('"clean", "bootJar"', source)
        self.assertIn('"java", "-jar", str(boot_jar)', source)
        self.assertIn("production_boot_jar_sha256", source)
        for forbidden in (
            "testClasses",
            "runtimeClasspath",
            "AiRecoveryContractApplication",
            "ContractAdapter",
            "contract-provider-url",
            '"java", "-cp"',
        ):
            self.assertNotIn(forbidden, source)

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

    def test_every_result_has_phase_kill_source_jar_environment_and_cleanup(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        for token in (
            '"phase_reached"',
            '"exact_sigkill_confirmed"',
            '"commit"',
            '"tree"',
            '"inventory_sha256"',
            '"production_boot_jar_sha256"',
            '"environment"',
            '"cleanup"',
        ):
            self.assertIn(token, source)

    def test_process_kill_occurs_during_reviewable_locked_insert(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        self.assertIn("LOCK TABLE run_distance_analysis_snapshot IN SHARE MODE", source)
        self.assertIn("WORKER_NOT_BLOCKED_DURING_INSERT", source)
        self.assertIn("reap_process(backend1, signal.SIGKILL)", source)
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
        self.assertIn("privacy_scan(log_paths, forbidden_values)", source)
        self.assertIn('"unrestricted_logs_stored": False', source)
        self.assertIn("write_and_seal_evidence", source)
        self.assertNotIn("traceback", source.lower())
        self.assertNotIn("print(exception", source)

    def test_startup_failure_still_owns_reaps_and_summarizes_spawned_jvm(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        spawn = source.index("backend1, backend1_port = spawn_backend")
        wait_for_health = source.index("wait_backend(backend1_port)", spawn)
        cleanup = source.index('cleanup["backend_before_reaped"] = reap_process(backend1)')
        self.assertLess(spawn, wait_for_health)
        self.assertLess(wait_for_health, cleanup)
        self.assertIn('cleanup["backend_after_reaped"] = reap_process(backend2)', source)
        self.assertIn('cleanup["blocker_reaped"]', source)

    def test_pass_and_fail_paths_privacy_scan_then_seal_read_only(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        finally_block = source.index("finally:", source.index("def run_one_shot"))
        cleanup = source.index('cleanup["database_removed"]', finally_block)
        scan = source.index("privacy_scan(log_paths, forbidden_values)", cleanup)
        write = source.index("write_and_seal_evidence(", scan)
        self.assertLess(cleanup, scan)
        self.assertLess(scan, write)
        self.assertIn("path.chmod(0o444)", source)
        self.assertIn("path.chmod(0o555)", source)
        self.assertIn("run_directory.chmod(0o555)", source)
        self.assertIn("RAW_ROOT.chmod(0o555)", source)

    def test_cleanup_targets_only_named_resources_and_verifies_absence(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        self.assertIn('["docker", "rm", "-f", name]', source)
        self.assertIn('["docker", "inspect", name]', source)
        self.assertIn('["docker", "network", "rm", name]', source)
        self.assertIn('["docker", "network", "inspect", name]', source)
        self.assertIn('"database_removed"', source)
        self.assertIn('"redis_removed"', source)
        self.assertIn('"network_removed"', source)
        self.assertIn('"backend_before_reaped"', source)
        self.assertIn('"backend_after_reaped"', source)
        self.assertIn('"blocker_reaped"', source)
        self.assertIn('"temporary_directory_removed"', source)
        self.assertNotIn("docker system prune", source)


if __name__ == "__main__":
    unittest.main()
