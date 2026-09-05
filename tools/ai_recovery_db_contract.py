from __future__ import annotations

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
REDACTIONS: set[str] = set()


class ContractFailure(RuntimeError):
    pass


def run(args: list[str], *, env: dict[str, str] | None = None) -> str:
    completed = subprocess.run(
        args,
        cwd=ROOT,
        env=env,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )
    if completed.returncode != 0:
        diagnostic = completed.stdout[-600:]
        for secret in REDACTIONS:
            diagnostic = diagnostic.replace(secret, "[REDACTED]")
        raise ContractFailure(
            f"command failed: {args[0]} {args[1]}: {diagnostic.strip()}"
        )
    return completed.stdout.strip()


def wait_for_postgres(container: str, password: str) -> None:
    for _ in range(60):
        check = subprocess.run(
            [
                "docker", "exec", "-e", f"PGPASSWORD={password}", container,
                "psql", "-U", "postgres", "-d", "runningcity",
                "-Atqc", "SELECT 1",
            ],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        if check.returncode == 0:
            return
        time.sleep(0.5)
    raise ContractFailure("postgres readiness timeout")


def migrate(
    network: str,
    database: str,
    password: str,
    *,
    target: str | None = None,
) -> None:
    args = [
        "docker", "run", "--rm", "--pull=never", "--network", network,
        "-v", f"{ROOT / 'Backend/src/main/resources/db/migration'}:/flyway/sql:ro",
        "-v", f"{ROOT / 'deploy/db/flyway/flyway.conf'}:/flyway/conf/rcv2.conf:ro",
        FLYWAY_IMAGE,
        "-configFiles=/flyway/conf/rcv2.conf",
        "-connectRetries=10", "-connectRetriesInterval=1",
        f"-url=jdbc:postgresql://{database}:5432/runningcity",
        "-user=postgres", f"-password={password}",
    ]
    if target is not None:
        args.append(f"-target={target}")
    args.append("migrate")
    run(args)


def main() -> int:
    nonce = uuid.uuid4().hex[:12]
    network = f"rcv2-ai-net-{nonce}"
    database = f"rcv2-ai-db-{nonce}"
    password = secrets.token_urlsafe(24)
    REDACTIONS.add(password)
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
        ])
        created_database = True
        wait_for_postgres(database, password)
        run([
            "docker", "exec", "-e", f"PGPASSWORD={password}", database,
            "psql", "-U", "postgres", "-d", "runningcity",
            "-v", "ON_ERROR_STOP=1", "-c",
            "CREATE EXTENSION IF NOT EXISTS postgis",
        ])
        migrate(network, database, password, target="3")
        run([
            "docker", "exec", "-e", f"PGPASSWORD={password}", database,
            "psql", "-U", "postgres", "-d", "runningcity",
            "-v", "ON_ERROR_STOP=1", "-c", """
            WITH owner AS (
              INSERT INTO users (email)
              VALUES ('finish-v4-adoption@example.invalid')
              RETURNING user_id
            )
            INSERT INTO run_session (
              user_id, type, device_type, start_time, end_time, total_distance
            )
            SELECT user_id, 'NORMAL', 'PHONE',
                   CURRENT_TIMESTAMP - INTERVAL '1 minute', CURRENT_TIMESTAMP, 1000
            FROM owner;
            INSERT INTO run_session (user_id, type, device_type)
            SELECT user_id, 'NORMAL', 'PHONE'
            FROM users WHERE email = 'finish-v4-adoption@example.invalid';
            """,
        ])
        migrate(network, database, password, target="5")
        adoption = run([
            "docker", "exec", "-e", f"PGPASSWORD={password}", database,
            "psql", "-U", "postgres", "-d", "runningcity", "-Atqc", """
            SELECT count(*) = 2
                   AND bool_and(finish_payload_schema_version IS NULL)
                   AND bool_and(finish_payload_sha256 IS NULL)
            FROM run_session
            WHERE user_id = (
              SELECT user_id FROM users
              WHERE email = 'finish-v4-adoption@example.invalid'
            )
            """,
        ])
        if adoption != "t":
            raise ContractFailure("V4 adoption changed legacy run_session rows")
        run([
            "docker", "exec", "-e", f"PGPASSWORD={password}", database,
            "psql", "-U", "postgres", "-d", "runningcity",
            "-v", "ON_ERROR_STOP=1", "-c", """
            WITH owner AS (
              INSERT INTO users (email)
              VALUES ('snapshot-pre-activation@example.invalid')
              RETURNING user_id
            )
            INSERT INTO run_session (
              user_id, type, device_type, start_time, end_time,
              finish_payload_schema_version, finish_payload_sha256
            )
            SELECT user_id, 'NORMAL', 'PHONE',
                   CURRENT_TIMESTAMP - INTERVAL '1 minute', CURRENT_TIMESTAMP,
                   1, repeat('7', 64)
            FROM owner;
            SELECT pg_sleep(0.01);
            """,
        ])
        migrate(network, database, password, target="9")
        migrate(network, database, password)
        lane_adoption = run([
            "docker", "exec", "-e", f"PGPASSWORD={password}", database,
            "psql", "-U", "postgres", "-d", "runningcity", "-Atqc", """
            SELECT count(*) > 0
                   AND bool_and(coaching_generation_lane IS NULL)
                   AND bool_and(coaching_selection_policy_version IS NULL)
                   AND bool_and(coaching_selected_at IS NULL)
            FROM run_session
            """,
        ])
        if lane_adoption != "t":
            raise ContractFailure("V13 adoption selected or rewrote an existing session")
        port = run(["docker", "port", database, "5432/tcp"]).rsplit(":", 1)[1]
        test_env = os.environ.copy()
        test_env.update({
            "AI_RECOVERY_DB_URL": f"jdbc:postgresql://127.0.0.1:{port}/runningcity",
            "AI_RECOVERY_DB_USER": "postgres",
            "AI_RECOVERY_DB_PASSWORD": password,
        })
        output = run([
            "bash", "Backend/gradlew", "-p", "Backend", "test", "--rerun-tasks",
            "--tests",
            "com.runningcity.report.job.repository.AiGenerationJobClaimRepositoryTest",
            "--tests",
            "com.runningcity.report.job.service.AiJobCreationTransactionTest",
            "--tests",
            "com.runningcity.report.job.service.AiJobWorkerContractTest",
            "--tests",
            "com.runningcity.report.job.service.AiJobQueryServiceTest",
            "--tests",
            "com.runningcity.run.service.RunRewardFailClosedDatabaseTest",
            "--tests",
            "com.runningcity.run.service.RunFinishTerminalIdempotencyDatabaseTest",
            "--tests",
            "com.runningcity.run.ownership.OwnedFinalizedRunAccessDatabaseTest",
            "--tests",
            "com.runningcity.run.reflection.RunReflectionSchemaDatabaseTest",
            "--tests",
            "com.runningcity.run.reflection.RunReflectionDatabaseTest",
            "--tests",
            "com.runningcity.run.reflection.ReflectionWaitBootstrapDatabaseTest",
            "--tests",
            "com.runningcity.run.analysis.distance.DistanceSnapshotSchemaDatabaseTest",
            "--tests",
            "com.runningcity.run.analysis.distance.DistanceSnapshotMaterializerDatabaseTest",
            "--tests",
            "com.runningcity.run.analysis.distance.DistanceSnapshotActivationSchemaDatabaseTest",
            "--tests",
            "com.runningcity.run.analysis.distance.DistanceSnapshotReconcilerDatabaseTest",
            "--tests",
            "com.runningcity.report.coaching.readiness.CoachingReadinessDatabaseTest",
            "--tests",
            "com.runningcity.report.coaching.input.CoachingInputDatabaseTest",
            "--tests",
            "com.runningcity.report.coaching.session.CoachingActiveSessionDatabaseTest",
            "--tests",
            "com.runningcity.report.coaching.activation.CoachingActivationDatabaseTest",
            "--tests",
            "com.runningcity.report.repository.ReportCoachingProjectionDatabaseTest",
        ], env=test_env)
        if "BUILD SUCCESSFUL" not in output:
            raise ContractFailure("Gradle did not report success")
        print("AI recovery DB contract: PASS")
        return 0
    except ContractFailure as failure:
        print(f"AI recovery DB contract: FAIL ({failure})", file=sys.stderr)
        return 1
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


if __name__ == "__main__":
    raise SystemExit(main())
