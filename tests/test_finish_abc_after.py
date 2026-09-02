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
            ROOT / ".evidence/raw/RCV2-FINISH-ABC-AFTER-001"
        ).exists()
        cls.runner = load_runner()
        cls.source = RUNNER.read_text(encoding="utf-8")

    def test_import_does_not_create_gate_two_artifact(self) -> None:
        self.assertEqual(
            self.raw_existed_before_import,
            self.runner.RAW_ROOT.exists(),
        )
        self.assertFalse(self.runner.RAW_ROOT.exists())

    def test_exact_base_tree_paths_and_new_raw_root_are_fixed(self) -> None:
        self.assertEqual(
            "c289713a686ea082d0269fcf56266aedd421dfa2",
            self.runner.EXACT_IMPLEMENTATION_BASE,
        )
        self.assertEqual(
            "e3df2752bd5622ea25c25ab08253dccf8d2f79d1",
            self.runner.EXACT_IMPLEMENTATION_TREE,
        )
        self.assertEqual(
            {
                ".gitignore",
                "tests/test_finish_abc_after.py",
                "tools/finish_abc_after.py",
            },
            set(self.runner.ALLOWED_HARNESS_PATHS),
        )
        ignored = subprocess.run(
            [
                "git",
                "check-ignore",
                ".evidence/raw/RCV2-FINISH-ABC-AFTER-001/probe",
            ],
            cwd=ROOT,
            stdout=subprocess.PIPE,
            text=True,
        )
        self.assertEqual(0, ignored.returncode)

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
        self.assertIn('status, reason = "STOP", failure.category', self.source)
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
