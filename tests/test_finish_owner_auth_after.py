from __future__ import annotations

import importlib.util
from pathlib import Path
import subprocess
import unittest


ROOT = Path(__file__).resolve().parents[1]
RUNNER = ROOT / "tools/finish_owner_auth_after.py"


def load_runner():
    spec = importlib.util.spec_from_file_location("finish_owner_auth_after_test", RUNNER)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class FinishOwnerAuthAfterTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.runner = load_runner()
        cls.source = RUNNER.read_text(encoding="utf-8")

    def test_raw_is_ignored_and_exact_correction_base_is_fixed(self) -> None:
        ignored = subprocess.run(
            [
                "git", "check-ignore",
                ".evidence/raw/RCV2-FINISH-OWNER-AUTH-AFTER-001/probe",
            ],
            cwd=ROOT,
            stdout=subprocess.PIPE,
            text=True,
        )
        self.assertEqual(0, ignored.returncode)
        self.assertEqual(
            "7a482b4397e72c9066b69f405376ac0984c321be",
            self.runner.EXACT_CORRECTION_BASE,
        )
        self.assertIn("AFTER_HARNESS_COMMIT_SCOPE_MISMATCH", self.source)
        self.assertIn("base.extract_head(tree)", self.source)
        self.assertIn('"Backend/gradlew", "-p", "Backend", "bootJar", "-q"', self.source)
        self.assertIn('"java", "-jar", str(boot_jars[0])', self.source)

    def test_classifier_closes_only_owner_correction(self) -> None:
        statuses = {
            "no_token": 401,
            "malformed": 401,
            "bad_signature": 401,
            "expired": 401,
            "query_mismatch": 403,
            "non_owner_finish": 404,
            "owner_create": 201,
            "owner_finish": 200,
            "owner_refinish": 200,
        }
        before = {
            "owner_exp": 0,
            "owner_credit": 0,
            "summary": {"total_distance": None},
        }
        first = {
            "owner_role": "A",
            "owner_exp": 3,
            "owner_credit": 2,
            "summary": {"total_distance": 1111.0},
            "input_projection": {"total_distance": 1111.0},
            "input_sha256": "one",
            "job_count": 1,
            "report_count": 1,
        }
        second = {
            **first,
            "summary": {"total_distance": 2222.0},
            "input_projection": {"total_distance": 1111.0},
        }

        result = self.runner.classify(statuses, before, first, second, {"started": 1})

        self.assertEqual("INVARIANT_PRESENT", result["authenticated_http_boundary"])
        self.assertEqual("INVARIANT_PRESENT", result["owner_match_required"])
        self.assertEqual("INVARIANT_MISSING", result["server_authoritative_reward"])
        self.assertEqual("INVARIANT_MISSING", result["terminal_summary_immutable"])
        self.assertEqual(
            "INVARIANT_MISSING",
            result["frozen_ai_input_matches_terminal_summary"],
        )
        self.assertEqual("INVARIANT_PRESENT", result["reward_applied_at_most_once"])

    def test_runner_does_not_record_token_or_login_secret_values(self) -> None:
        self.assertIn('"token_or_claim_values_recorded": False', self.source)
        self.assertIn('"tokens_or_passwords_recorded": False', self.source)
        self.assertNotIn("https://api.runningcity.com", self.source)
        self.assertIn("127.0.0.1", self.source)


if __name__ == "__main__":
    unittest.main()
