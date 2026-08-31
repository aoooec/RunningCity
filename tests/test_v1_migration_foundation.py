from __future__ import annotations

import hashlib
from pathlib import Path
import subprocess
import unittest


ROOT = Path(__file__).resolve().parents[1]
BASELINE_COMMIT = "815649e1d182ea66e8d53e7c46f4fe0ed8659297"
BASELINE_PATH = "Backend/src/main/resources/runningcity.sql"
BASELINE_SHA256 = (
    "a5904557f51e8ef251a32b8764b2864a00d32a4aa1e3877b1cf89b3948b60b06"
)
MIGRATION = (
    ROOT
    / "Backend/src/main/resources/db/migration/V1__master_815649e_baseline.sql"
)
MIGRATION_SHA256 = (
    "463847537f5e73ecb98db6492a1c44e9b1a9fa2a66d9895d794ea262b5a11fe7"
)
FLYWAY_CONF = ROOT / "deploy/db/flyway/flyway.conf"
PREFLIGHT_SQL = ROOT / "deploy/db/flyway/preflight.sql"


def sha256(value: bytes) -> str:
    return hashlib.sha256(value).hexdigest()


def baseline_source() -> bytes:
    return subprocess.run(
        ["git", "show", f"{BASELINE_COMMIT}:{BASELINE_PATH}"],
        cwd=ROOT,
        check=True,
        stdout=subprocess.PIPE,
    ).stdout


def expected_migration(source_bytes: bytes) -> bytes:
    source = source_bytes.decode("utf-8")
    extension_anchor = (
        "-- 필요 시 (PostGIS)\n"
        "CREATE EXTENSION IF NOT EXISTS postgis;\n"
    )
    defect_anchor = (
        "draw_type VARCHAR(20) DEFAULT 'single' "
        "CHECK (draw_type IN ('single', 'multi')), ,"
    )
    if source.count(extension_anchor) != 1:
        raise AssertionError("baseline PostGIS anchor changed")
    if source.count(defect_anchor) != 1:
        raise AssertionError("baseline draw_type defect anchor changed")

    source = source.replace(
        extension_anchor,
        (
            "-- Canonical V1 baseline extracted from "
            f"master@{BASELINE_COMMIT}.\n"
            f"-- Source SHA-256: {BASELINE_SHA256}\n"
            "-- PostGIS is an infrastructure prerequisite verified by "
            "the migration wrapper.\n"
        ),
    )
    source = source.replace(
        defect_anchor,
        (
            "draw_type VARCHAR(20) DEFAULT 'single' "
            "CHECK (draw_type IN "
            "('single', 'multi'))" + ","
        ),
    )
    normalized = "\n".join(line.rstrip(" \t") for line in source.split("\n"))
    return normalized.encode("utf-8")


class V1MigrationFoundationTest(unittest.TestCase):
    def test_v1_is_exact_baseline_plus_three_deterministic_repairs(self) -> None:
        source = baseline_source()
        migration = MIGRATION.read_bytes()

        self.assertEqual(sha256(source), BASELINE_SHA256)
        self.assertEqual(sha256(migration), MIGRATION_SHA256)
        self.assertEqual(migration, expected_migration(source))
        self.assertNotIn(b"CREATE EXTENSION IF NOT EXISTS postgis", migration)
        self.assertNotIn(b")), ,", migration)
        self.assertNotIn(b"run_reflection", migration)
        self.assertNotIn(b"run_session_analysis", migration)

    def test_v1_filename_is_unique_for_version_one(self) -> None:
        migration_dir = MIGRATION.parent
        version_one = sorted(
            path.name
            for path in migration_dir.glob("V1__*.sql")
            if path.is_file() and not path.is_symlink()
        )
        self.assertEqual(version_one, [MIGRATION.name])

    def test_flyway_configuration_is_fail_closed(self) -> None:
        settings: dict[str, str] = {}
        for line in FLYWAY_CONF.read_text(encoding="utf-8").splitlines():
            if not line or line.startswith("#"):
                continue
            key, value = line.split("=", 1)
            settings[key] = value

        self.assertEqual(settings["flyway.baselineOnMigrate"], "false")
        self.assertEqual(settings["flyway.outOfOrder"], "false")
        self.assertEqual(settings["flyway.mixed"], "false")
        self.assertEqual(settings["flyway.cleanDisabled"], "true")
        self.assertEqual(settings["flyway.validateOnMigrate"], "true")
        self.assertEqual(settings["flyway.validateMigrationNaming"], "true")
        self.assertEqual(settings["flyway.placeholderReplacement"], "false")
        self.assertEqual(settings["flyway.ignoreMigrationPatterns"], "")

    def test_preflight_rejects_unsupported_or_overprivileged_targets(self) -> None:
        preflight = PREFLIGHT_SQL.read_text(encoding="utf-8")

        for required in (
            "RCV2_DB_UNSUPPORTED_POSTGRES_MAJOR",
            "RCV2_DB_POSTGIS_3_5_REQUIRED",
            "RCV2_DB_CREATE_PRIVILEGE_REQUIRED",
            "RCV2_DB_MIGRATION_ROLE_OVERPRIVILEGED",
            "has_schema_privilege(current_user, 'public', 'CREATE')",
            "pg_auth_members",
        ):
            self.assertIn(required, preflight)


if __name__ == "__main__":
    unittest.main()
