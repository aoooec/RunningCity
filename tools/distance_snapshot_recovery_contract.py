from __future__ import annotations

import base64
import hashlib
import json
import os
from pathlib import Path
import secrets
import signal
import socket
import subprocess
import sys
import tarfile
import tempfile
import time
import urllib.error
import urllib.request
import uuid


ROOT = Path(__file__).resolve().parents[1]
RAW_ROOT = ROOT / ".evidence/raw/RCV2-DISTANCE-SNAPSHOT-RECOVERY-001"
POSTGIS_IMAGE = (
    "postgis/postgis@"
    "sha256:7d7925e334fceb6079c0a5d150e925f192cde2cf1dd78767ca843e2996d39829"
)
FLYWAY_IMAGE = (
    "flyway/flyway@"
    "sha256:66c0278f4398dd46b84d4108919a015b6ca03657a3d44ff2b349ad0602ace956"
)
REDIS_IMAGE = (
    "redis@"
    "sha256:e7723ff73d963f5cc6d9c4643ea3d989527a402a319239054e9472a7fb9219a2"
)
REDACTIONS: set[str] = set()


class ContractFailure(RuntimeError):
    pass


def sanitize(value: str) -> str:
    sanitized = value
    for secret in REDACTIONS:
        sanitized = sanitized.replace(secret, "[REDACTED]")
    return sanitized


def run(
    args: list[str],
    *,
    cwd: Path = ROOT,
    env: dict[str, str] | None = None,
) -> str:
    completed = subprocess.run(
        args,
        cwd=cwd,
        env=env,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )
    if completed.returncode != 0:
        detail = sanitize(completed.stdout[-500:]).strip()
        raise ContractFailure(f"COMMAND_FAILED:{args[0]}:{detail}")
    return completed.stdout.strip()


def wait(observe, accept, seconds: float, reason: str):
    deadline = time.monotonic() + seconds
    last = None
    while time.monotonic() < deadline:
        try:
            last = observe()
            if accept(last):
                return last
        except (OSError, urllib.error.URLError):
            pass
        time.sleep(0.1)
    raise ContractFailure(f"{reason}:{sanitize(repr(last))}")


def free_port() -> int:
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return int(sock.getsockname()[1])


def http_status(url: str) -> int:
    try:
        with urllib.request.urlopen(url, timeout=3) as response:
            response.read()
            return response.status
    except urllib.error.HTTPError as failure:
        failure.read()
        return failure.code


def extract_clean_head(target: Path) -> tuple[str, str, str]:
    if run(["git", "status", "--porcelain"]):
        raise ContractFailure("SOURCE_WORKTREE_NOT_CLEAN")
    commit = run(["git", "rev-parse", "HEAD"])
    tree = run(["git", "rev-parse", "HEAD^{tree}"])
    archive = subprocess.Popen(
        ["git", "archive", "--format=tar", commit],
        cwd=ROOT,
        stdout=subprocess.PIPE,
    )
    assert archive.stdout is not None
    with tarfile.open(fileobj=archive.stdout, mode="r|") as stream:
        for member in stream:
            resolved = (target / member.name).resolve()
            if target.resolve() != resolved and target.resolve() not in resolved.parents:
                raise ContractFailure("UNSAFE_ARCHIVE_ENTRY")
            stream.extract(member, target)
    if archive.wait() != 0:
        raise ContractFailure("GIT_ARCHIVE_FAILED")

    inventory = hashlib.sha256()
    for path in sorted(item for item in target.rglob("*") if item.is_file()):
        inventory.update(path.relative_to(target).as_posix().encode() + b"\0")
        inventory.update(hashlib.sha256(path.read_bytes()).digest())
    return commit, tree, inventory.hexdigest()


def postgres_ready(container: str, password: str) -> bool:
    completed = subprocess.run(
        [
            "docker", "exec", "-e", f"PGPASSWORD={password}", container,
            "psql", "-U", "postgres", "-d", "runningcity", "-Atqc", "SELECT 1",
        ],
        stdout=subprocess.PIPE,
        stderr=subprocess.DEVNULL,
        text=True,
    )
    return completed.returncode == 0 and completed.stdout.strip() == "1"


def psql(container: str, password: str, sql: str) -> str:
    return run([
        "docker", "exec", "-e", f"PGPASSWORD={password}", container,
        "psql", "-U", "postgres", "-d", "runningcity", "-Atqc", sql,
    ])


def docker_port(container: str, internal: str) -> int:
    return int(run(["docker", "port", container, internal]).rsplit(":", 1)[1])


def migrate(tree: Path, network: str, database: str, password: str) -> None:
    run([
        "docker", "run", "--rm", "--pull=never", "--network", network,
        "-v", f"{tree / 'Backend/src/main/resources/db/migration'}:/flyway/sql:ro",
        "-v", f"{tree / 'deploy/db/flyway/flyway.conf'}:/flyway/conf/contract.conf:ro",
        FLYWAY_IMAGE,
        "-configFiles=/flyway/conf/contract.conf",
        "-connectRetries=10", "-connectRetriesInterval=1",
        f"-url=jdbc:postgresql://{database}:5432/runningcity",
        "-user=postgres", f"-password={password}", "migrate",
    ])


def contract_classpath(tree: Path) -> str:
    output = run([
        "bash", "Backend/gradlew", "-p", "Backend", "-I",
        str((tree / "tools/v2_ai_recovery_contract.init.gradle").resolve()),
        "printAiRecoveryContractClasspath", "-q",
    ], cwd=tree)
    return output.splitlines()[-1]


def start_backend(
    tree: Path,
    classpath: str,
    database_port: int,
    redis_port: int,
    password: str,
    jwt_secret: str,
    application_name: str,
    log_path: Path,
) -> subprocess.Popen:
    port = free_port()
    env = os.environ.copy()
    env.update({
        "DB_URL": (
            f"jdbc:postgresql://127.0.0.1:{database_port}/runningcity"
            f"?ApplicationName={application_name}"
        ),
        "DB_USERNAME": "postgres",
        "DB_PASSWORD": password,
        "REDIS_HOST": "127.0.0.1",
        "REDIS_PORT": str(redis_port),
        "REDIS_PASSWORD": password,
        "GMS_API_KEY": "synthetic",
        "GMS_BASE_URL": "http://127.0.0.1:9",
        "GMS_PATH_OPENAI": "unused",
        "JWT_ISSUER": "https://snapshot-recovery.invalid",
        "JWT_SECRET_BASE64": jwt_secret,
        "JWT_ACCESS_TOKEN_TTL": "5m",
        "SPRING_MAIN_BANNER_MODE": "off",
    })
    log = log_path.open("wb")
    process = subprocess.Popen([
        "java", "-cp", classpath, "com.runningcity.RunningCityApplication",
        f"--server.port={port}",
        "--spring.jpa.hibernate.ddl-auto=none",
        "--spring.jpa.show-sql=false",
        "--runningcity.ai.recovery.mode=LEGACY",
        "--runningcity.distance-snapshot.reconciliation.enabled=true",
        "--runningcity.distance-snapshot.reconciliation.poll-interval=100",
        "--runningcity.distance-snapshot.reconciliation.initial-delay=0",
        "--logging.level.org.springframework.web=INFO",
        "--logging.level.org.springframework.data.redis=INFO",
        "--logging.level.com.runningcity=INFO",
    ], cwd=tree, env=env, stdout=log, stderr=subprocess.STDOUT)
    wait(
        lambda: http_status(f"http://127.0.0.1:{port}/api/v1/actuator/health"),
        lambda status: status == 200,
        60,
        "BACKEND_STARTUP_TIMEOUT",
    )
    return process


def stop_process(process: subprocess.Popen | None, sig: int = signal.SIGTERM) -> None:
    if process is None or process.poll() is not None:
        return
    os.kill(process.pid, sig)
    try:
        process.wait(timeout=10)
    except subprocess.TimeoutExpired:
        os.kill(process.pid, signal.SIGKILL)
        process.wait(timeout=5)


def remove_container(name: str) -> bool:
    subprocess.run(
        ["docker", "rm", "-f", name],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    return subprocess.run(
        ["docker", "inspect", name],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    ).returncode != 0


def remove_network(name: str) -> bool:
    subprocess.run(
        ["docker", "network", "rm", name],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    return subprocess.run(
        ["docker", "network", "inspect", name],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    ).returncode != 0


def main() -> int:
    run_id = time.strftime("%Y%m%dT%H%M%SZ", time.gmtime()) + "-" + uuid.uuid4().hex[:8]
    raw = RAW_ROOT / run_id
    raw.mkdir(parents=True, exist_ok=False)
    password = secrets.token_urlsafe(24)
    jwt_secret = base64.b64encode(secrets.token_bytes(32)).decode()
    finish_sha = "6" * 64
    synthetic_email = f"snapshot-recovery-{uuid.uuid4().hex}@example.invalid"
    REDACTIONS.update({password, jwt_secret, finish_sha, synthetic_email})
    nonce = uuid.uuid4().hex[:10]
    network = f"rcv2-snapshot-net-{nonce}"
    database = f"rcv2-snapshot-db-{nonce}"
    redis = f"rcv2-snapshot-redis-{nonce}"
    blocker = backend1 = backend2 = None
    created_network = created_database = created_redis = False
    result: dict[str, object] = {"contract": "RCV2-DISTANCE-SNAPSHOT-RECOVERY-001"}
    failure: str | None = None

    try:
        with tempfile.TemporaryDirectory(prefix="rcv2-snapshot-recovery-") as directory:
            tree = Path(directory).resolve()
            commit, git_tree, inventory = extract_clean_head(tree)
            result.update({"commit": commit, "tree": git_tree, "inventory_sha256": inventory})

            for image in (POSTGIS_IMAGE, FLYWAY_IMAGE, REDIS_IMAGE):
                run(["docker", "image", "inspect", image])
            run(["docker", "network", "create", network])
            created_network = True
            run([
                "docker", "run", "-d", "--pull=never", "--name", database,
                "--network", network, "-p", "127.0.0.1::5432",
                "-e", f"POSTGRES_PASSWORD={password}",
                "-e", "POSTGRES_DB=runningcity", POSTGIS_IMAGE,
            ])
            created_database = True
            run([
                "docker", "run", "-d", "--pull=never", "--name", redis,
                "--network", network, "-p", "127.0.0.1::6379",
                REDIS_IMAGE, "redis-server", "--requirepass", password,
            ])
            created_redis = True
            wait(
                lambda: postgres_ready(database, password),
                lambda ready: ready,
                30,
                "POSTGRES_STARTUP_TIMEOUT",
            )
            run([
                "docker", "exec", "-e", f"PGPASSWORD={password}", database,
                "psql", "-U", "postgres", "-d", "runningcity",
                "-v", "ON_ERROR_STOP=1", "-c",
                "CREATE EXTENSION IF NOT EXISTS postgis",
            ])
            migrate(tree, network, database, password)
            database_port = docker_port(database, "5432/tcp")
            redis_port = docker_port(redis, "6379/tcp")
            classpath = contract_classpath(tree)

            session_id = int(psql(database, password, f"""
                WITH owner AS (
                    INSERT INTO users (email) VALUES ('{synthetic_email}')
                    RETURNING user_id
                ), source AS (
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256
                    )
                    SELECT user_id, 'NORMAL', 'PHONE',
                           CURRENT_TIMESTAMP - INTERVAL '1 minute', CURRENT_TIMESTAMP,
                           1, '{finish_sha}'
                    FROM owner
                    RETURNING session_id
                ), route AS (
                    INSERT INTO run_route (session_id, route_geom, length_m)
                    SELECT session_id,
                           ST_GeomFromText('LINESTRING Z (0 0 0, 1 1 0)', 5179),
                           1234.5
                    FROM source
                )
                SELECT session_id FROM source
            """))

            blocker = subprocess.Popen([
                "docker", "exec", "-e", f"PGPASSWORD={password}",
                "-e", "PGAPPNAME=rcv2-distance-recovery-blocker", database,
                "psql", "-U", "postgres", "-d", "runningcity", "-v", "ON_ERROR_STOP=1",
                "-c", (
                    "BEGIN; LOCK TABLE run_distance_analysis_snapshot IN SHARE MODE; "
                    "SELECT pg_sleep(120);"
                ),
            ], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            wait(
                lambda: int(psql(database, password, """
                    SELECT count(*) FROM pg_locks locks
                    JOIN pg_class relation ON relation.oid = locks.relation
                    WHERE relation.relname = 'run_distance_analysis_snapshot'
                      AND locks.mode = 'ShareLock' AND locks.granted
                """)),
                lambda count: count == 1,
                10,
                "INSERT_BLOCKER_NOT_READY",
            )

            backend1 = start_backend(
                tree, classpath, database_port, redis_port, password, jwt_secret,
                "rcv2-distance-recovery-worker-1", raw / "backend-before-kill.log",
            )
            wait(
                lambda: int(psql(database, password, """
                    SELECT count(*) FROM pg_stat_activity
                    WHERE application_name = 'rcv2-distance-recovery-worker-1'
                      AND wait_event_type = 'Lock'
                      AND query ILIKE '%run_distance_analysis_snapshot%'
                      AND query ILIKE '%INSERT%'
                """)),
                lambda count: count == 1,
                10,
                "WORKER_NOT_BLOCKED_DURING_INSERT",
            )

            killed_pid = backend1.pid
            stop_process(backend1, signal.SIGKILL)
            if backend1.returncode != -signal.SIGKILL:
                raise ContractFailure("EXACT_JVM_KILL_NOT_CONFIRMED")
            wait(
                lambda: int(psql(database, password, """
                    SELECT count(*) FROM pg_stat_activity
                    WHERE application_name = 'rcv2-distance-recovery-worker-1'
                """)),
                lambda count: count == 0,
                10,
                "KILLED_WORKER_DB_SESSION_REMAINED",
            )
            psql(database, password, """
                SELECT pg_terminate_backend(pid) FROM pg_stat_activity
                WHERE application_name = 'rcv2-distance-recovery-blocker'
            """)
            blocker.wait(timeout=10)

            source_after_kill = int(psql(database, password, f"""
                SELECT count(*) FROM run_session
                WHERE session_id = {session_id} AND end_time IS NOT NULL
                  AND finish_payload_schema_version = 1
                  AND finish_payload_sha256 IS NOT NULL
            """))
            snapshots_after_kill = int(psql(database, password, f"""
                SELECT count(*) FROM run_distance_analysis_snapshot
                WHERE source_session_id = {session_id}
            """))
            if source_after_kill != 1 or snapshots_after_kill != 0:
                raise ContractFailure("ROLLBACK_DID_NOT_PRESERVE_DISCOVERABLE_SOURCE")

            backend2 = start_backend(
                tree, classpath, database_port, redis_port, password, jwt_secret,
                "rcv2-distance-recovery-worker-2", raw / "backend-after-restart.log",
            )
            recovered = wait(
                lambda: psql(database, password, f"""
                    SELECT count(*) || ':' || min(status) || ':' ||
                           min(canonical_metres)::text
                    FROM run_distance_analysis_snapshot
                    WHERE source_session_id = {session_id}
                """),
                lambda value: value == "1:AVAILABLE:1235",
                15,
                "RESTART_DID_NOT_RECOVER_SNAPSHOT",
            )
            time.sleep(0.5)
            if int(psql(database, password, f"""
                SELECT count(*) FROM run_distance_analysis_snapshot
                WHERE source_session_id = {session_id}
            """)) != 1:
                raise ContractFailure("RESTART_CREATED_DUPLICATE_SNAPSHOT")
            stop_process(backend2)

            for log_path in (raw / "backend-before-kill.log", raw / "backend-after-restart.log"):
                log_text = log_path.read_text(encoding="utf-8", errors="replace")
                for forbidden in REDACTIONS | {"1234.5", "LINESTRING Z"}:
                    if forbidden and forbidden in log_text:
                        raise ContractFailure("FORBIDDEN_RUNTIME_VALUE_IN_LOG")

            result.update({
                "status": "PASS",
                "scenario": "JVM_KILL_DURING_LOCKED_INSERT_THEN_RESTART",
                "exact_sigkill_confirmed": killed_pid > 0,
                "source_after_kill": source_after_kill,
                "snapshots_after_kill": snapshots_after_kill,
                "recovered_snapshot": recovered,
                "claim_boundary": "AT_MOST_ONE_PERSISTED_NOT_EXACTLY_ONCE_EXECUTION",
                "environment": {
                    "postgis_image": POSTGIS_IMAGE,
                    "flyway_image": FLYWAY_IMAGE,
                    "redis_image": REDIS_IMAGE,
                    "host_bindings_loopback_only": True,
                    "docker_network_internal": False,
                    "external_provider_used": False,
                },
            })
    except (ContractFailure, subprocess.TimeoutExpired) as exception:
        failure = sanitize(str(exception))
        result.update({"status": "FAIL", "error_code": failure.split(":", 1)[0]})
    finally:
        stop_process(backend1)
        stop_process(backend2)
        if blocker is not None and blocker.poll() is None:
            blocker.terminate()
            try:
                blocker.wait(timeout=5)
            except subprocess.TimeoutExpired:
                blocker.kill()
                blocker.wait(timeout=5)
        cleanup = {
            "database_removed": (not created_database) or remove_container(database),
            "redis_removed": (not created_redis) or remove_container(redis),
            "network_removed": (not created_network) or remove_network(network),
        }
        result["cleanup"] = cleanup
        (raw / "result.json").write_text(
            json.dumps(result, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )

    if failure is not None or not all(result["cleanup"].values()):
        print("Distance snapshot recovery contract: FAIL", file=sys.stderr)
        return 1
    print("Distance snapshot recovery contract: PASS")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
