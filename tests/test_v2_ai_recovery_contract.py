from __future__ import annotations

import importlib.util
from pathlib import Path
import subprocess
import tempfile
from unittest import mock
import unittest


ROOT = Path(__file__).resolve().parents[1]
RUNNER = ROOT / "tools/v2_ai_recovery_contract.py"
FAKE = ROOT / "tools/v2_ai_recovery_fake_provider.py"


def load(path: Path, name: str):
    spec = importlib.util.spec_from_file_location(name, path)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class AiRecoveryContractStaticTest(unittest.TestCase):
    def test_raw_root_is_ignored_and_runner_uses_exact_commit_archive(self) -> None:
        ignored = subprocess.run(
            ["git", "check-ignore", ".evidence/raw/RCV2-AI-RECOVERY-001/probe"],
            cwd=ROOT, stdout=subprocess.PIPE, text=True,
        )
        self.assertEqual(0, ignored.returncode)
        source = RUNNER.read_text(encoding="utf-8")
        self.assertIn('["git", "archive", "--format=tar", commit]', source)
        self.assertIn("INSUFFICIENT_PRE_EXPIRY_SAFETY_MARGIN", source)
        self.assertIn('"provider_timeout_ms": 5000', source)
        self.assertIn('"lease_ms": 15000', source)

    def test_fake_persists_only_scenario_cursor_counts_and_lifecycle(self) -> None:
        source = FAKE.read_text(encoding="utf-8")
        self.assertIn("PRAGMA journal_mode=WAL", source)
        self.assertIn("PRAGMA synchronous=FULL", source)
        self.assertIn("PRAGMA wal_checkpoint(TRUNCATE)", source)
        for forbidden in ("canonical_payload", "request_body", "prompt", "credential"):
            self.assertNotIn(forbidden, source)

    def test_fake_state_survives_a_new_state_instance(self) -> None:
        fake = load(FAKE, "v2_ai_recovery_fake_provider_test")
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "state.sqlite"
            first = fake.State(path)
            first.configure(["server_5xx", "success"])
            call_no, outcome = first.start_call()
            first.finish(call_no, "COMPLETED")
            first.checkpoint()

            second = fake.State(path)
            next_call, next_outcome = second.start_call()

            self.assertEqual((1, "server_5xx"), (call_no, outcome))
            self.assertEqual((2, "success"), (next_call, next_outcome))
            self.assertEqual(2, second.snapshot()["started"])

    def test_profiles_keep_restart_and_short_timeout_contracts_separate(self) -> None:
        base = ROOT / "Backend/src/test/resources/ai-recovery-contract"
        for name in ("process-1-stall.properties", "process-2-success.properties"):
            text = (base / name).read_text(encoding="utf-8")
            self.assertIn("provider-timeout=5s", text)
            self.assertIn("lease-duration=15s", text)
        runner = RUNNER.read_text(encoding="utf-8")
        self.assertIn('"provider-timeout":"250ms"', runner)
        self.assertIn('"claim_boundary": "AT_LEAST_ONCE_BOUNDED_NOT_EXACTLY_ONCE"', runner)

    def test_postgres_readiness_retries_failure_then_accepts_exact_success(self) -> None:
        runner = load(RUNNER, "v2_ai_recovery_contract_readiness_test")
        failed = subprocess.CompletedProcess([], 1, stdout="")
        ready = subprocess.CompletedProcess([], 0, stdout="1\n")
        with mock.patch.object(
                runner.subprocess, "run", side_effect=[failed, ready]
        ) as subprocess_run:
            observed = runner.wait(
                lambda: runner.postgres_ready("exact-container", "secret"),
                lambda value: value, 1, "POSTGRES_STARTUP_TIMEOUT"
            )
        self.assertTrue(observed)
        command = subprocess_run.call_args_list[0].args[0]
        self.assertEqual("exact-container", command[command.index("-h") + 1])
        self.assertEqual("5432", command[command.index("-p") + 1])

    def test_flyway_has_bounded_connection_retry(self) -> None:
        source = RUNNER.read_text(encoding="utf-8")
        self.assertIn('"-connectRetries=10", "-connectRetriesInterval=1"', source)

    def test_gradle_init_script_is_absolute_inside_exact_archive(self) -> None:
        runner = load(RUNNER, "v2_ai_recovery_contract_gradle_path_test")
        with tempfile.TemporaryDirectory() as directory:
            tree = Path(directory).resolve()
            command = runner.contract_classpath_command(tree)

        init_path = Path(command[command.index("-I") + 1])
        self.assertTrue(init_path.is_absolute())
        self.assertEqual(
            tree / "tools/v2_ai_recovery_contract.init.gradle", init_path
        )
        self.assertEqual(["-p", "Backend"], command[2:4])

    def test_finish_key_is_stable_per_session_and_unique_across_sessions(self) -> None:
        runner = load(RUNNER, "v2_ai_recovery_contract_finish_key_test")

        first = runner.finish_payload(41)
        retry = runner.finish_payload(41)
        second = runner.finish_payload(42)

        self.assertEqual(first, retry)
        self.assertEqual("synthetic-contract-key-41", first["clientSecretKey"])
        self.assertEqual("synthetic-contract-key-42", second["clientSecretKey"])
        self.assertNotEqual(first["clientSecretKey"], second["clientSecretKey"])

    def test_readiness_timeout_stops_with_stable_reason(self) -> None:
        runner = load(RUNNER, "v2_ai_recovery_contract_timeout_test")
        with self.assertRaisesRegex(runner.Stop, "POSTGRES_STARTUP_TIMEOUT"):
            runner.wait(lambda: False, lambda value: value, 0.01,
                        "POSTGRES_STARTUP_TIMEOUT")


if __name__ == "__main__":
    unittest.main()
