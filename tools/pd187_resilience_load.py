from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
import time
import uuid


ROOT = Path(__file__).resolve().parents[1]
POSTGIS_IMAGE = (
    "postgis/postgis@"
    "sha256:7d7925e334fceb6079c0a5d150e925f192cde2cf1dd78767ca843e2996d39829"
)
FLYWAY_IMAGE = (
    "flyway/flyway@"
    "sha256:66c0278f4398dd46b84d4108919a015b6ca03657a3d44ff2b349ad0602ace956"
)
TEST_CLASS = (
    "com.runningcity.report.job.service.Pd187ResilienceLoadTest"
)


class LoadFailure(RuntimeError):
    pass


def run(
    args: list[str],
    *,
    env: dict[str, str] | None = None,
    secrets_to_redact: tuple[str, ...] = (),
) -> str:
    completed = subprocess.run(
        args,
        cwd=ROOT,
        env=env,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )
    if completed.returncode != 0:
        diagnostic = completed.stdout[-1200:]
        for value in secrets_to_redact:
            diagnostic = diagnostic.replace(value, "[REDACTED]")
        raise LoadFailure(
            f"command failed ({args[0]}): {diagnostic.strip()}"
        )
    return completed.stdout


def wait_for_postgres(container: str, password: str) -> None:
    for _ in range(90):
        ready = subprocess.run(
            [
                "docker", "exec", "-e", f"PGPASSWORD={password}",
                container, "psql", "-U", "postgres", "-d", "runningcity",
                "-Atqc", "SELECT 1",
            ],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        if ready.returncode == 0:
            return
        time.sleep(0.5)
    raise LoadFailure("postgres readiness timeout")


def migrate(network: str, database: str, password: str) -> None:
    run(
        [
            "docker", "run", "--rm", "--pull=never", "--network", network,
            "-v", f"{ROOT / 'Backend/src/main/resources/db/migration'}:/flyway/sql:ro",
            "-v", f"{ROOT / 'deploy/db/flyway/flyway.conf'}:/flyway/conf/rcv2.conf:ro",
            FLYWAY_IMAGE,
            "-configFiles=/flyway/conf/rcv2.conf",
            "-connectRetries=10",
            "-connectRetriesInterval=1",
            f"-url=jdbc:postgresql://{database}:5432/runningcity",
            "-user=postgres",
            f"-password={password}",
            "migrate",
        ],
        secrets_to_redact=(password,),
    )


def checksum_results(output_dir: Path) -> dict[str, str]:
    checksums: dict[str, str] = {}
    for path in sorted(output_dir.glob("*.json")):
        json.loads(path.read_text(encoding="utf-8"))
        checksums[path.name] = hashlib.sha256(path.read_bytes()).hexdigest()
    return checksums


def execute(profile: str, suite: str, output_dir: Path) -> None:
    nonce = uuid.uuid4().hex[:12]
    network = f"pd187-net-{nonce}"
    database = f"pd187-db-{nonce}"
    password = secrets.token_urlsafe(24)
    created_network = False
    created_database = False
    try:
        run(["docker", "image", "inspect", POSTGIS_IMAGE])
        run(["docker", "image", "inspect", FLYWAY_IMAGE])
        run(["docker", "network", "create", network])
        created_network = True
        run([
            "docker", "run", "-d", "--pull=never", "--name", database,
            "--network", network, "--platform", "linux/amd64",
            "-p", "127.0.0.1::5432",
            "-e", f"POSTGRES_PASSWORD={password}",
            "-e", "POSTGRES_DB=runningcity",
            POSTGIS_IMAGE,
        ], secrets_to_redact=(password,))
        created_database = True
        wait_for_postgres(database, password)
        run([
            "docker", "exec", "-e", f"PGPASSWORD={password}", database,
            "psql", "-U", "postgres", "-d", "runningcity",
            "-v", "ON_ERROR_STOP=1", "-c",
            "CREATE EXTENSION IF NOT EXISTS postgis",
        ], secrets_to_redact=(password,))
        migrate(network, database, password)
        port = run(["docker", "port", database, "5432/tcp"]).strip().rsplit(":", 1)[1]
        commit = run(["git", "rev-parse", "HEAD"]).strip()
        env = os.environ.copy()
        env.update({
            "AI_RECOVERY_DB_URL": (
                f"jdbc:postgresql://127.0.0.1:{port}/runningcity"
            ),
            "AI_RECOVERY_DB_USER": "postgres",
            "AI_RECOVERY_DB_PASSWORD": password,
            "PD187_LOAD_ENABLED": "true",
            "PD187_PROFILE": profile,
            "PD187_OUTPUT_DIR": str(output_dir),
            "PD187_COMMIT": commit,
        })
        tests = TEST_CLASS
        if suite == "pool":
            tests += ".databasePoolContentionWithRealisticPhoneFinishPayloads"
        elif suite == "concurrency":
            tests += ".providerConcurrencyOneTwoFourSeparatesCapacityModels"
        elif profile == "baseline" or suite == "provider":
            tests += ".controlledProviderLatencyDegradationBeforeOrAfter"
        output = run([
            "bash", "Backend/gradlew", "-p", "Backend", "test",
            "--rerun-tasks", "--tests", tests,
        ], env=env, secrets_to_redact=(password,))
        if "BUILD SUCCESSFUL" not in output:
            raise LoadFailure("Gradle did not report success")
        checksums = checksum_results(output_dir)
        if not checksums:
            raise LoadFailure("no sanitized aggregate result was produced")
        print(json.dumps({
            "status": "PASS",
            "profile": profile,
            "result_count": len(checksums),
            "checksums": checksums,
        }, sort_keys=True))
    finally:
        if created_database:
            subprocess.run(
                ["docker", "rm", "-f", database],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
        if created_network:
            subprocess.run(
                ["docker", "network", "rm", network],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--profile", choices=("baseline", "improved"), required=True)
    parser.add_argument(
        "--suite", choices=("provider", "all", "pool", "concurrency"), default="all"
    )
    parser.add_argument("--output-dir", type=Path, required=True)
    args = parser.parse_args()
    args.output_dir.mkdir(parents=True, exist_ok=True)
    if any(args.output_dir.iterdir()):
        raise LoadFailure("output directory must be empty")
    execute(args.profile, args.suite, args.output_dir.resolve())
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except LoadFailure as failure:
        print(f"PD-187 resilience load: FAIL ({failure})", file=sys.stderr)
        raise SystemExit(1)
