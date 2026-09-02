from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
MIGRATION = (
    ROOT
    / "Backend/src/main/resources/db/migration/V4__run_finish_terminal_fingerprint.sql"
)
REPOSITORY = (
    ROOT
    / "Backend/src/main/java/com/runningcity/run/repository/RunNativeRepository.java"
)
SERVICE = ROOT / "Backend/src/main/java/com/runningcity/run/service/RunService.java"
CONTROLLER = (
    ROOT / "Backend/src/main/java/com/runningcity/run/controller/RunController.java"
)


class FinishTerminalIdempotencyContractTest(unittest.TestCase):
    def test_v4_is_additive_and_preserves_legacy_null_fingerprints(self) -> None:
        sql = MIGRATION.read_text(encoding="utf-8")
        self.assertIn("ADD COLUMN finish_payload_schema_version SMALLINT", sql)
        self.assertIn("ADD COLUMN finish_payload_sha256 CHAR(64)", sql)
        self.assertIn("run_session_finish_fingerprint_pair_chk", sql)
        self.assertIn("finish_payload_schema_version = 1", sql)
        self.assertIn("^[0-9a-f]{64}$", sql)
        self.assertIn("finish_payload_sha256 IS NULL\n            OR end_time IS NOT NULL", sql)
        self.assertNotIn("UPDATE run_session", sql)
        self.assertNotIn(
            "ADD COLUMN finish_payload_schema_version SMALLINT NOT NULL", sql
        )
        self.assertNotIn("ADD COLUMN finish_payload_sha256 CHAR(64) NOT NULL", sql)

    def test_repository_owns_the_row_lock_and_four_outcomes(self) -> None:
        source = REPOSITORY.read_text(encoding="utf-8")
        self.assertIn("WHERE session_id = :sid AND user_id = :uid", source)
        self.assertIn("FOR UPDATE", source)
        self.assertIn("WHERE end_time IS NULL", source)
        for outcome in (
            "NOT_FOUND",
            "FIRST_APPLIED",
            "IDEMPOTENT_RETRY",
            "CONFLICT",
        ):
            self.assertIn(outcome, source)

    def test_only_first_apply_reaches_completion_and_router(self) -> None:
        service = SERVICE.read_text(encoding="utf-8")
        controller = CONTROLLER.read_text(encoding="utf-8")
        retry_return = service.index("return FinishSessionOutcome.IDEMPOTENT_RETRY")
        completion = service.index("completionJobPort.onFinishedPhoneRun")
        self.assertLess(retry_return, completion)
        self.assertIn(
            "outcome == RunService.FinishSessionOutcome.FIRST_APPLIED",
            controller,
        )
        self.assertIn("generationRouter.afterPhoneCompletion", controller)


if __name__ == "__main__":
    unittest.main()
