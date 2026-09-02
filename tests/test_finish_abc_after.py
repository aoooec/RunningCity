from __future__ import annotations

import ast
import copy
import importlib.util
import json
from pathlib import Path
import stat
import subprocess
import sys
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[1]
RUNNER = ROOT / "tools/finish_abc_after.py"
OLD_RUNNER = ROOT / "tools/finish_owner_auth_after.py"
OLD_TEST = ROOT / "tests/test_finish_owner_auth_after.py"


def load_runner():
    spec = importlib.util.spec_from_file_location("finish_abc_after_test", RUNNER)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


class FinishAbcAfterGateOneTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.raw_existed_before_import = (
            ROOT / ".evidence/raw/RCV2-FINISH-ABC-AFTER-003"
        ).exists()
        cls.runner = load_runner()
        cls.source = RUNNER.read_text(encoding="utf-8")

    def test_import_does_not_create_current_gate_artifact(self) -> None:
        self.assertEqual(
            self.raw_existed_before_import,
            self.runner.RAW_ROOT.exists(),
        )
        self.assertFalse(self.runner.RAW_ROOT.exists())

    def test_exact_base_tree_paths_and_new_raw_root_are_fixed(self) -> None:
        self.assertEqual("RCV2-FINISH-ABC-AFTER-003", self.runner.ARTIFACT_ID)
        self.assertEqual(
            {
                "RCV2-FINISH-ABC-AFTER-001",
                "RCV2-FINISH-ABC-AFTER-002",
            },
            set(self.runner.PREDECESSOR_ARTIFACT_IDS),
        )
        self.assertNotIn(
            self.runner.ARTIFACT_ID,
            self.runner.PREDECESSOR_ARTIFACT_IDS,
        )
        self.assertEqual(
            ROOT / ".evidence/raw/RCV2-FINISH-ABC-AFTER-003",
            self.runner.RAW_ROOT,
        )
        self.assertEqual(
            "c289713a686ea082d0269fcf56266aedd421dfa2",
            self.runner.EXACT_IMPLEMENTATION_BASE,
        )
        self.assertEqual(
            "e3df2752bd5622ea25c25ab08253dccf8d2f79d1",
            self.runner.EXACT_IMPLEMENTATION_TREE,
        )
        self.assertEqual(
            "3db19ed917078c26ba85fca6db3be92c849e8c0d",
            self.runner.EXACT_PREDECESSOR_H,
        )
        self.assertEqual(
            "d15f059e0cbde53b3b6a4947f0a44b510dd7f8a8",
            self.runner.EXACT_PREDECESSOR_TREE,
        )
        self.assertEqual(
            "701a0a7ec006f9e5bf04856ae55a89e9e34017d1",
            self.runner.EXACT_PREDECESSOR_H2,
        )
        self.assertEqual(
            "452f0ad1db07d279cb839fd754d3daf88650bea5",
            self.runner.EXACT_PREDECESSOR_H2_TREE,
        )
        self.assertEqual(
            "b0c1f587597bc6ede3ee63f44c8c65e34c51e3d7",
            self.runner.EXACT_PREDECESSOR_H3,
        )
        self.assertEqual(
            "d7c2363c5f945ff474c5965a1ee778fd89601d49",
            self.runner.EXACT_PREDECESSOR_H3_TREE,
        )
        self.assertEqual(
            {
                ".gitignore",
                "tests/test_finish_abc_after.py",
                "tools/finish_abc_after.py",
            },
            set(self.runner.ALLOWED_HARNESS_PATHS),
        )
        self.assertEqual(
            {
                "tests/test_finish_abc_after.py",
                "tools/finish_abc_after.py",
            },
            set(self.runner.ALLOWED_SUCCESSOR_PATHS),
        )
        self.assertEqual(
            set(self.runner.ALLOWED_HARNESS_PATHS),
            set(self.runner.ALLOWED_ADDITIVE_PATHS),
        )
        self.assertEqual(
            set(self.runner.ALLOWED_HARNESS_PATHS),
            set(self.runner.ALLOWED_H4_PATHS),
        )
        for artifact_id in (
            "RCV2-FINISH-ABC-AFTER-001",
            "RCV2-FINISH-ABC-AFTER-002",
            "RCV2-FINISH-ABC-AFTER-003",
        ):
            with self.subTest(artifact_id=artifact_id):
                ignored = subprocess.run(
                    [
                        "git",
                        "check-ignore",
                        f".evidence/raw/{artifact_id}/probe",
                    ],
                    cwd=ROOT,
                    stdout=subprocess.PIPE,
                    text=True,
                )
                self.assertEqual(0, ignored.returncode)

    def test_raw_root_preflight_guard_is_bounded(self) -> None:
        self.assertIn('"git", "check-ignore"', self.source)
        self.assertIn('raise ContractStop("RAW_ROOT_NOT_IGNORED")', self.source)

    def test_network_contract_keeps_loopback_publishes_without_internal(self) -> None:
        tree = ast.parse(self.source)
        main = next(
            node for node in tree.body
            if isinstance(node, ast.FunctionDef) and node.name == "main"
        )
        main_source = ast.get_source_segment(self.source, main)
        self.assertIsNotNone(main_source)
        assert main_source is not None
        self.assertIn(
            'base.run(["docker", "network", "create", network])',
            main_source,
        )
        self.assertNotIn(
            '["docker", "network", "create", "--internal", network]',
            main_source,
        )
        self.assertEqual(1, main_source.count('"127.0.0.1::5432"'))
        self.assertEqual(1, main_source.count('"127.0.0.1::6379"'))

    def test_evidence_environment_states_exact_network_boundary(self) -> None:
        migration = {"latest_version": 4}
        self.assertEqual(
            {
                "postgis_image": self.runner.base.POSTGIS,
                "flyway_image": self.runner.base.FLYWAY,
                "redis_image": self.runner.base.REDIS,
                "host_bindings_loopback_only": True,
                "docker_network_internal": False,
                "external_provider_used": False,
                "boot_jar_health": "UP",
                "migration": migration,
            },
            self.runner.evidence_environment(migration),
        )
        self.assertNotIn(
            "loopback_only",
            self.runner.evidence_environment(migration),
        )

    def test_base_stop_is_bounded_without_exception_text(self) -> None:
        secret = "docker inspect failed at /private/secret with token=abc"
        self.assertEqual(
            ("STOP", "BASE_HELPER_STOP"),
            self.runner.exception_outcome(self.runner.base.Stop(secret)),
        )
        self.assertEqual(
            ("STOP", "PINNED_IMAGE_MISSING"),
            self.runner.exception_outcome(
                self.runner.ContractStop("PINNED_IMAGE_MISSING")
            ),
        )
        self.assertEqual(
            ("FAIL", "OWNER_CREATE_FAILED"),
            self.runner.exception_outcome(
                self.runner.ContractFail("OWNER_CREATE_FAILED")
            ),
        )
        self.assertEqual(
            ("STOP", "UNEXPECTED_EXCEPTION"),
            self.runner.exception_outcome(RuntimeError(secret)),
        )
        manifest = self.runner.minimal_safe_manifest()
        manifest["reason_category"] = "BASE_HELPER_STOP"
        encoded = json.dumps(manifest, sort_keys=True)
        self.assertNotIn(secret, encoded)
        self.runner.validate_manifest_privacy(manifest, {secret})

    def test_step_tracker_records_only_forward_bounded_transitions(self) -> None:
        tracker = self.runner.StepTracker()
        self.assertEqual(
            {
                "failed_step": "NONE",
                "last_completed_step": "INITIALIZED",
            },
            tracker.observation(failed=False),
        )
        tracker.begin(self.runner.Step.SOURCE_GUARDS)
        self.assertEqual(
            {
                "failed_step": "SOURCE_GUARDS",
                "last_completed_step": "INITIALIZED",
            },
            tracker.observation(failed=True),
        )
        tracker.complete()
        tracker.begin(self.runner.Step.PINNED_IMAGES)
        tracker.complete()
        self.assertEqual(
            {
                "failed_step": "NONE",
                "last_completed_step": "PINNED_IMAGES",
            },
            tracker.observation(failed=False),
        )
        with self.assertRaises(ValueError):
            tracker.begin(self.runner.Step.SOURCE_GUARDS)
        with self.assertRaises(ValueError):
            tracker.begin(self.runner.Step.NONE)

    def test_existing_a_only_harness_is_not_referenced_or_modified_by_design(self) -> None:
        self.assertTrue(OLD_RUNNER.is_file())
        self.assertTrue(OLD_TEST.is_file())
        self.assertNotIn("RCV2-FINISH-OWNER-AUTH-AFTER-001", self.source)
        self.assertNotIn("finish_owner_auth_after", self.source)

    def test_source_compiles_and_main_is_guarded(self) -> None:
        compile(self.source, str(RUNNER), "exec")
        tree = ast.parse(self.source)
        guarded = [
            node for node in tree.body
            if isinstance(node, ast.If)
            and isinstance(node.test, ast.Compare)
            and isinstance(node.test.left, ast.Name)
            and node.test.left.id == "__name__"
        ]
        self.assertEqual(1, len(guarded))
        self.assertIn('if __name__ == "__main__":', self.source)

    def test_boot_jar_path_cwd_and_loopback_contract_are_exact(self) -> None:
        self.assertTrue((ROOT / "Backend/gradlew").is_file())
        self.assertIn(
            "rootProject.name = 'Backend'",
            (ROOT / "Backend/settings.gradle").read_text(encoding="utf-8"),
        )
        self.assertEqual(
            Path("build/libs/Backend-1.0-SNAPSHOT.jar"),
            self.runner.BOOT_JAR_RELATIVE,
        )
        command = self.runner.boot_jar_command(12345)
        self.assertEqual(
            [
                "java",
                "-jar",
                "build/libs/Backend-1.0-SNAPSHOT.jar",
                "--server.address=127.0.0.1",
                "--server.port=12345",
                "--runningcity.ai.recovery.mode=LEGACY",
                "--spring.jpa.hibernate.ddl-auto=none",
                "--spring.jpa.show-sql=false",
            ],
            command,
        )
        self.assertIn('backend_dir = tree / "Backend"', self.source)
        self.assertIn("cwd=backend_dir", self.source)
        self.assertNotIn("boot_jars[0]", self.source)
        self.assertNotIn("https://api.runningcity.com", self.source)

    def test_reward_owner_and_terminal_payloads_are_separated(self) -> None:
        reward_cases = self.runner.rejected_reward_payloads()
        self.assertEqual(
            ["reward_empty_object", "reward_zero", "reward_positive"],
            [name for name, _ in reward_cases],
        )
        self.assertEqual({}, reward_cases[0][1]["rewards"])
        self.assertEqual({"exp": 0, "credit": 0}, reward_cases[1][1]["rewards"])
        self.assertEqual(
            {"exp": 800, "credit": 40},
            reward_cases[2][1]["rewards"],
        )
        self.assertIsNone(self.runner.ACCEPTED_FINISH["rewards"])

        retry = self.runner.semantic_retry_payload()
        self.assertNotIn("rewards", retry)
        self.assertNotEqual(
            self.runner.ACCEPTED_FINISH["clientSecretKey"],
            retry["clientSecretKey"],
        )
        self.assertEqual(
            list(reversed(self.runner.ACCEPTED_FINISH["cadenceRecords"])),
            retry["cadenceRecords"],
        )
        self.assertEqual(
            self.runner.ACCEPTED_FINISH["gpsPoints"],
            retry["gpsPoints"],
        )

        different = self.runner.different_retry_payload()
        self.assertNotIn("rewards", different)
        self.assertNotEqual(
            self.runner.ACCEPTED_FINISH["summary"],
            different["summary"],
        )

    def test_complete_passing_observation_is_pass(self) -> None:
        result = self.runner.classify(self.passing_observation())
        self.assertTrue(result.passed)
        self.assertEqual((), result.failures)

    def test_each_material_invariant_independently_forces_fail(self) -> None:
        mutations = {
            "auth": lambda value: value["http"]["no_token"].update(status=200),
            "reward_status": lambda value: value["reward_rejections"][0].update(
                status=200
            ),
            "reward_mutation": lambda value: value["reward_rejections"][1].update(
                state_unchanged=False
            ),
            "same_retry_mutation": lambda value: value.update(
                semantic_retry_state_unchanged=False
            ),
            "different_retry_mutation": lambda value: value.update(
                different_retry_state_unchanged=False
            ),
            "owner_totals": lambda value: value.update(owner_totals_unchanged=False),
            "counts": lambda value: value["main_state"]["counts"].update(report=0),
            "projection": lambda value: value["main_state"].update(
                current_frozen_projection_match=False
            ),
            "provider": lambda value: value["provider"].update(started=2),
            "legacy_hash": lambda value: value["legacy_state"].update(
                finish_sha256="b" * 64
            ),
            "migration": lambda value: value["migration"].update(latest_version=3),
        }
        for name, mutate in mutations.items():
            with self.subTest(name=name):
                observed = self.passing_observation()
                mutate(observed)
                result = self.runner.classify(observed)
                self.assertFalse(result.passed)
                self.assertTrue(result.failures)

    def test_manifest_privacy_allowlist_rejects_keys_and_secret_values(self) -> None:
        manifest = self.runner.minimal_safe_manifest()
        self.runner.validate_manifest_privacy(manifest, {"synthetic-secret"})

        forbidden = copy.deepcopy(manifest)
        forbidden["db"] = {"password": "not-recorded"}
        with self.assertRaises(self.runner.ContractStop):
            self.runner.validate_manifest_privacy(forbidden, set())

        leaked = copy.deepcopy(manifest)
        leaked["source"] = {"category": "synthetic-secret"}
        with self.assertRaises(self.runner.ContractStop):
            self.runner.validate_manifest_privacy(leaked, {"synthetic-secret"})

        expanded = copy.deepcopy(manifest)
        expanded["extra"] = True
        with self.assertRaises(self.runner.ContractStop):
            self.runner.validate_manifest_privacy(expanded, set())

        for field in ("failed_step", "last_completed_step"):
            with self.subTest(field=field):
                unbounded = copy.deepcopy(manifest)
                unbounded["environment"][field] = (
                    "docker inspect /private/secret token=abc"
                )
                with self.assertRaises(self.runner.ContractStop):
                    self.runner.validate_manifest_privacy(unbounded, set())

    def test_sealed_evidence_has_only_three_read_only_json_files(self) -> None:
        with tempfile.TemporaryDirectory() as temp_name:
            raw = Path(temp_name) / "raw"
            raw.mkdir()
            manifest = self.runner.minimal_safe_manifest()
            cleanup = {
                "backend_stopped": True,
                "containers_removed": True,
                "network_removed": True,
            }
            self.runner.seal_raw(raw, manifest, cleanup, {"synthetic-secret"})
            try:
                self.assertEqual(
                    {
                        "cleanup-receipt.json",
                        "run-manifest.json",
                        "sha256.json",
                    },
                    {path.name for path in raw.iterdir()},
                )
                hashes = json.loads((raw / "sha256.json").read_text())
                self.assertEqual(
                    {"cleanup-receipt.json", "run-manifest.json"},
                    set(hashes),
                )
                self.assertEqual(0o555, stat.S_IMODE(raw.stat().st_mode))
                for path in raw.iterdir():
                    self.assertEqual(0o444, stat.S_IMODE(path.stat().st_mode))
            finally:
                raw.chmod(0o755)
                for path in raw.iterdir():
                    path.chmod(0o644)

    def test_status_contract_has_no_inconclusive_or_rerun_path(self) -> None:
        self.assertIn('status, reason = "PASS", "NONE"', self.source)
        self.assertIn('status, reason = "FAIL", "INVARIANT_MISMATCH"', self.source)
        self.assertIn('return "STOP", "BASE_HELPER_STOP"', self.source)
        self.assertIn('return "STOP", failure.category', self.source)
        self.assertIn('return "STOP", "UNEXPECTED_EXCEPTION"', self.source)
        self.assertNotIn("type(failure).__name__", self.source)
        self.assertNotIn("INCONCLUSIVE", self.source)
        self.assertNotIn("retry_runner", self.source)
        self.assertIn("exist_ok=False", self.source)

    def passing_observation(self) -> dict[str, object]:
        response = {
            "no_token": {"status": 401, "code": None},
            "malformed": {"status": 401, "code": None},
            "bad_signature": {"status": 401, "code": None},
            "expired": {"status": 401, "code": None},
            "query_mismatch": {"status": 403, "code": "COMMON_4030"},
            "non_owner": {"status": 404, "code": "RUN_4040"},
            "owner_create": {"status": 201, "code": "COMMON_2000"},
            "first_apply": {"status": 200, "code": "COMMON_2000"},
            "semantic_retry": {"status": 200, "code": "COMMON_2000"},
            "different_retry": {"status": 409, "code": "RUN_4091"},
            "legacy_retry": {"status": 409, "code": "RUN_4091"},
        }
        counts = {
            "gps": 2,
            "cadence": 2,
            "heart_rate": 2,
            "route": 1,
            "input": 1,
            "job": 1,
            "report": 1,
        }
        main = {
            "finalized": True,
            "finish_schema_version": 1,
            "finish_sha256": "a" * 64,
            "input_sha256": "b" * 64,
            "job_state": "SUCCEEDED",
            "reward_meta_present": False,
            "counts": counts,
            "current_frozen_projection_match": True,
            "current_projection_sha256": "c" * 64,
            "frozen_projection_sha256": "c" * 64,
            "state_sha256": "d" * 64,
        }
        legacy = {
            "finalized": True,
            "finish_schema_version": None,
            "finish_sha256": None,
            "counts": {
                "gps": 0,
                "cadence": 0,
                "heart_rate": 0,
                "route": 0,
                "input": 0,
                "job": 0,
                "report": 0,
            },
        }
        return {
            "http": response,
            "reward_rejections": [
                {
                    "shape": shape,
                    "status": 400,
                    "code": "RUN_4009",
                    "state_unchanged": True,
                    "provider_started": 0,
                }
                for shape in (
                    "reward_empty_object",
                    "reward_zero",
                    "reward_positive",
                )
            ],
            "query_mismatch_db_unchanged": True,
            "non_owner_state_unchanged": True,
            "semantic_retry_state_unchanged": True,
            "different_retry_state_unchanged": True,
            "legacy_retry_state_unchanged": True,
            "owner_totals_unchanged": True,
            "main_state": main,
            "legacy_state": legacy,
            "provider": {
                "started": 1,
                "completed": 1,
                "active": 0,
                "connection_closed": 0,
            },
            "migration": {
                "version_count": 4,
                "latest_version": 4,
                "all_success": True,
                "history_sha256": "e" * 64,
            },
        }


if __name__ == "__main__":
    unittest.main()
