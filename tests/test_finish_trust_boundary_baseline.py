from __future__ import annotations

import importlib.util
from pathlib import Path
import subprocess
import unittest


ROOT = Path(__file__).resolve().parents[1]
RUNNER = ROOT / "tools/finish_trust_boundary_baseline.py"


def load_runner():
    spec = importlib.util.spec_from_file_location("finish_trust_boundary_baseline_test", RUNNER)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class FinishTrustBoundaryBaselineTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.runner = load_runner()
        cls.source = RUNNER.read_text(encoding="utf-8")

    def test_raw_root_is_ignored_and_run_is_bound_to_exact_base(self) -> None:
        ignored = subprocess.run(
            ["git", "check-ignore", ".evidence/raw/RCV2-FINISH-TRUST-001/probe"],
            cwd=ROOT, stdout=subprocess.PIPE, text=True,
        )
        self.assertEqual(0, ignored.returncode)
        self.assertEqual(
            "0d2c5f9e24cf9bbca149b72ad871333b2ff8cfbe",
            self.runner.EXACT_BASE,
        )
        self.assertIn('base.run(["git", "status", "--porcelain"])', self.source)
        self.assertIn('"HARNESS_COMMIT_SCOPE_MISMATCH"', self.source)
        self.assertIn('"exact_product_base": EXACT_BASE', self.source)
        self.assertIn("base.extract_head(tree)", self.source)

    def test_evidence_shape_omits_sensitive_record_values(self) -> None:
        shape = self.runner.request_shape(self.runner.FIRST)
        encoded = str(shape)
        self.assertEqual({"gps": 2, "cadence": 1, "heart_rate": 1}, shape["record_counts"])
        for forbidden in ("synthetic-finish-trust-key", "37.0", "127.0", "121"):
            self.assertNotIn(forbidden, encoded)

    def test_classifier_identifies_missing_invariants_and_preserved_idempotency(self) -> None:
        before = {
            "owner_exp": 0, "owner_credit": 0, "caller_exp": 0, "caller_credit": 0,
        }
        first = {
            "owner_role": "A", "owner_exp": 3, "owner_credit": 2,
            "caller_exp": 0, "caller_credit": 0,
            "summary": {"total_distance": 1111.0},
            "input_projection": {"total_distance": 1111.0},
            "input_sha256": "a", "job_count": 1, "report_count": 1,
        }
        second = {
            "owner_role": "A", "owner_exp": 3, "owner_credit": 2,
            "caller_exp": 0, "caller_credit": 0,
            "summary": {"total_distance": 2222.0},
            "input_projection": {"total_distance": 1111.0},
            "input_sha256": "a", "job_count": 1, "report_count": 1,
        }
        result = self.runner.classify(before, first, second, {"started": 1})

        for name in (
            "unauthenticated_http_boundary", "owner_match_required",
            "server_authoritative_reward", "terminal_summary_immutable",
            "frozen_ai_input_matches_terminal_summary",
        ):
            self.assertEqual("INVARIANT_MISSING", result[name])
        self.assertEqual("INVARIANT_PRESENT", result["reward_applied_at_most_once"])
        self.assertEqual("INVARIANT_PRESENT", result["single_ai_job_report_after_refinish"])

    def test_runner_uses_small_reward_markers_and_no_external_endpoint(self) -> None:
        self.assertEqual({"exp": 3, "credit": 2}, self.runner.FIRST["rewards"])
        self.assertEqual({"exp": 1, "credit": 1}, self.runner.SECOND["rewards"])
        self.assertNotIn("https://", self.source)
        self.assertIn("127.0.0.1", self.source)


if __name__ == "__main__":
    unittest.main()
