import json
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT / "docs/v2/fixtures/distance-envelope-001.json"
POLICY_VERSION = "RCV2-DISTANCE-ENVELOPE-001"


class DistanceEnvelopePolicyFixtureTest(unittest.TestCase):
    def setUp(self):
        self.document = json.loads(FIXTURE.read_text(encoding="utf-8"))

    def test_contract_and_case_catalog_are_fixed(self):
        self.assertEqual(POLICY_VERSION, self.document["policy_version"])
        self.assertEqual(
            {
                "metric": "DISTANCE",
                "unit": "METRES",
                "operator": "GTE",
                "target_grid_m": 100,
                "product_min_m": 1000,
                "product_max_m": 40000,
            },
            self.document["contract"],
        )
        self.assertEqual(
            [
                "increase_percent_cap",
                "increase_one_km_cap",
                "increase_anchor_below_baseline",
                "increase_without_anchor",
                "submitted_maintain",
                "easy_dissatisfied_reduces",
                "very_hard_satisfied_reduces",
                "skipped_maintains",
                "timed_out_maintains",
                "distance_missing",
                "distance_invalid",
                "below_product_min",
                "above_product_max",
                "whole_metre_grid_rounding",
                "minimum_hard_floor",
                "absolute_max_growth_cap",
            ],
            [case["id"] for case in self.document["cases"]],
        )

    def test_inputs_and_expected_results_have_exact_shapes(self):
        input_keys = {
            "distance_outcome",
            "current_distance_m",
            "reflection_terminal",
            "perceived_effort",
            "satisfaction",
            "prior_30d_max_distance_m",
        }
        result_keys = {
            "policy_version",
            "decision_kind",
            "direction",
            "metric",
            "unit",
            "operator",
            "target_grid_m",
            "lower_bound_m",
            "upper_bound_m",
            "no_proposal_reason",
        }
        for case in self.document["cases"]:
            with self.subTest(case=case["id"]):
                self.assertEqual(input_keys, set(case["input"]))
                self.assertEqual(result_keys, set(case["expected"]))
                self.assertEqual(POLICY_VERSION, case["expected"]["policy_version"])
                self.assertEqual("DISTANCE", case["expected"]["metric"])
                self.assertEqual("METRES", case["expected"]["unit"])
                self.assertEqual("GTE", case["expected"]["operator"])
                self.assertEqual(100, case["expected"]["target_grid_m"])

    def test_fixture_contains_no_prohibited_policy_inputs(self):
        prohibited = {
            "profile_goal",
            "fitness_level",
            "heart_rate",
            "pace",
            "note",
            "prompt",
            "provider",
            "user_id",
            "session_id",
            "current_time",
        }
        serialized = json.dumps(self.document, sort_keys=True).lower()
        for field in prohibited:
            with self.subTest(field=field):
                self.assertNotIn(field, serialized)


if __name__ == "__main__":
    unittest.main()
