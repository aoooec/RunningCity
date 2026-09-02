from __future__ import annotations

import base64
import hashlib
import json
import os
from pathlib import Path
import secrets
import shutil
import signal
import socket
import stat
import subprocess
import sys
import tarfile
import tempfile
import time
import urllib.error
import urllib.request
import uuid


ROOT = Path(__file__).resolve().parents[1]
CONTRACT = "RCV2-DISTANCE-SNAPSHOT-RECOVERY-003"
RAW_ROOT = ROOT / f".evidence/raw/{CONTRACT}"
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
    def __init__(self, code: str):
        super().__init__(code)
        self.code = code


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
        raise ContractFailure(f"COMMAND_FAILED_{Path(args[0]).name.upper()}")
    return completed.stdout.strip()


def wait(observe, accept, seconds: float, failure_code: str):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        try:
            observed = observe()
            if accept(observed):
                return observed
        except (OSError, urllib.error.URLError):
            pass
        time.sleep(0.1)
    raise ContractFailure(failure_code)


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
                archive.kill()
                archive.wait()
                raise ContractFailure("UNSAFE_ARCHIVE_ENTRY")
            stream.extract(member, target)
    if archive.wait() != 0:
        raise ContractFailure("GIT_ARCHIVE_FAILED")

    inventory = hashlib.sha256()
    for path in sorted(item for item in target.rglob("*") if item.is_file()):
        inventory.update(path.relative_to(target).as_posix().encode() + b"\0")
        inventory.update(hashlib.sha256(path.read_bytes()).digest())
    return commit, tree, inventory.hexdigest()


def build_production_boot_jar(tree: Path) -> tuple[Path, str]:
    run(
        ["bash", "Backend/gradlew", "-p", "Backend", "clean", "bootJar"],
        cwd=tree,
    )
    jars = [
        path for path in (tree / "Backend/build/libs").glob("*.jar")
        if not path.name.endswith("-plain.jar")
    ]
    if len(jars) != 1:
        raise ContractFailure("PRODUCTION_BOOT_JAR_NOT_UNIQUE")
    jar = jars[0].resolve()
    digest = hashlib.sha256(jar.read_bytes()).hexdigest()
    return jar, digest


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


def spawn_backend(
    tree: Path,
    boot_jar: Path,
    database_port: int,
    redis_port: int,
    password: str,
    jwt_secret: str,
    application_name: str,
    log_path: Path,
    *,
    reconciliation_enabled: bool,
) -> tuple[subprocess.Popen, int]:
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
    with log_path.open("wb") as log:
        process = subprocess.Popen([
            "java", "-jar", str(boot_jar),
            f"--server.port={port}",
            "--spring.jpa.hibernate.ddl-auto=none",
            "--spring.jpa.show-sql=false",
            "--runningcity.ai.recovery.mode=LEGACY",
            "--runningcity.distance-snapshot.reconciliation.enabled="
            + str(reconciliation_enabled).lower(),
            "--runningcity.distance-snapshot.reconciliation.poll-interval=100",
            "--runningcity.distance-snapshot.reconciliation.initial-delay=0",
            "--logging.level.org.springframework.web=INFO",
            "--logging.level.org.springframework.data.redis=INFO",
            "--logging.level.com.runningcity=INFO",
        ], cwd=tree, env=env, stdout=log, stderr=subprocess.STDOUT)
    return process, port


def wait_backend(port: int) -> None:
    wait(
        lambda: http_status(f"http://127.0.0.1:{port}/api/v1/actuator/health"),
        lambda status: status == 200,
        60,
        "PRODUCTION_BOOT_JAR_STARTUP_TIMEOUT",
    )


def reap_process(
    process: subprocess.Popen | None,
    sig: int = signal.SIGTERM,
    *,
    allow_sigkill: bool = True,
) -> bool:
    if process is None:
        return True
    try:
        if process.poll() is None:
            os.kill(process.pid, sig)
            try:
                process.wait(timeout=30 if not allow_sigkill else 10)
            except subprocess.TimeoutExpired:
                if not allow_sigkill:
                    return False
                os.kill(process.pid, signal.SIGKILL)
                process.wait(timeout=5)
    except (OSError, subprocess.TimeoutExpired):
        return process.poll() is not None
    return process.poll() is not None


def remove_container(name: str, created: bool) -> bool:
    if not created:
        return True
    try:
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
    except OSError:
        return False


def remove_network(name: str, created: bool) -> bool:
    if not created:
        return True
    try:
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
    except OSError:
        return False


def privacy_scan(paths: list[Path], forbidden_values: set[str]) -> None:
    forbidden_literals = {
        "Authorization: Bearer",
        "password=",
        "token=",
        "LINESTRING Z",
        "1234.5",
    }
    for path in paths:
        if not path.exists() or not path.is_file():
            continue
        text = path.read_text(encoding="utf-8", errors="replace")
        for forbidden in forbidden_values | forbidden_literals:
            if forbidden and forbidden in text:
                raise ContractFailure("PRIVACY_SCAN_FAILED")


def log_summary(paths: list[Path]) -> dict[str, object]:
    summaries: list[dict[str, object]] = []
    for path in paths:
        if not path.exists():
            continue
        data = path.read_bytes()
        summaries.append({
            "role": path.stem,
            "bytes": len(data),
            "lines": data.count(b"\n"),
            "sha256": hashlib.sha256(data).hexdigest(),
        })
    return {"unrestricted_logs_stored": False, "logs": summaries}


def seal_evidence(run_directory: Path) -> None:
    for path in run_directory.rglob("*"):
        if path.is_file():
            path.chmod(0o444)
    for path in sorted(
        (item for item in run_directory.rglob("*") if item.is_dir()),
        key=lambda value: len(value.parts),
        reverse=True,
    ):
        path.chmod(0o555)
    run_directory.chmod(0o555)
    RAW_ROOT.chmod(0o555)

    for path in run_directory.rglob("*"):
        expected = 0o444 if path.is_file() else 0o555
        if stat.S_IMODE(path.stat().st_mode) != expected:
            raise ContractFailure("EVIDENCE_SEAL_VERIFICATION_FAILED")
    if stat.S_IMODE(run_directory.stat().st_mode) != 0o555:
        raise ContractFailure("EVIDENCE_SEAL_VERIFICATION_FAILED")
    if stat.S_IMODE(RAW_ROOT.stat().st_mode) != 0o555:
        raise ContractFailure("EVIDENCE_SEAL_VERIFICATION_FAILED")


def initial_result() -> dict[str, object]:
    return {
        "contract": CONTRACT,
        "scenario": "JVM_KILL_DURING_LOCKED_INSERT_THEN_RESTART",
        "status": "FAIL",
        "error_code": "RUN_INCOMPLETE",
        "phase_reached": "INITIALIZED",
        "exact_sigkill_confirmed": False,
        "source": {
            "commit": None,
            "tree": None,
            "inventory_sha256": None,
            "production_boot_jar_sha256": None,
        },
        "environment": {
            "postgis_image": POSTGIS_IMAGE,
            "flyway_image": FLYWAY_IMAGE,
            "redis_image": REDIS_IMAGE,
            "host_bindings_loopback_only": True,
            "docker_network_internal": False,
            "external_provider_used": False,
        },
        "cleanup": {
            "backend_before_reaped": False,
            "backend_after_reaped": False,
            "blocker_reaped": False,
            "database_removed": False,
            "redis_removed": False,
            "network_removed": False,
            "temporary_directory_removed": False,
        },
        "privacy_scan_passed": False,
        "evidence_sealed": False,
        "claim_boundary": "AT_MOST_ONE_PERSISTED_NOT_EXACTLY_ONCE_EXECUTION",
    }


def write_and_seal_evidence(
    run_directory: Path,
    result: dict[str, object],
    summaries: dict[str, object],
    forbidden_values: set[str],
) -> None:
    result_path = run_directory / "result.json"
    summary_path = run_directory / "runtime-log-summary.json"
    result["privacy_scan_passed"] = True
    result["evidence_sealed"] = True
    try:
        result_path.write_text(
            json.dumps(result, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
        summary_path.write_text(
            json.dumps(summaries, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
        try:
            privacy_scan([result_path, summary_path], forbidden_values)
        except ContractFailure:
            result["status"] = "FAIL"
            result["error_code"] = "PRIVACY_SCAN_FAILED"
            result["privacy_scan_passed"] = False
            result_path.write_text(
                json.dumps(result, indent=2, sort_keys=True) + "\n",
                encoding="utf-8",
            )
    finally:
        seal_evidence(run_directory)


def run_one_shot() -> int:
    if RAW_ROOT.exists():
        print("Distance snapshot recovery contract: REFUSED (RAW_003_ROOT_EXISTS)")
        return 2

    run_id = time.strftime("%Y%m%dT%H%M%SZ", time.gmtime()) + "-" + uuid.uuid4().hex[:8]
    run_directory = RAW_ROOT / run_id
    result = initial_result()
    password = secrets.token_urlsafe(24)
    jwt_secret = base64.b64encode(secrets.token_bytes(32)).decode()
    finish_sha = "6" * 64
    synthetic_email = f"snapshot-recovery-{uuid.uuid4().hex}@example.invalid"
    forbidden_values = {password, jwt_secret, finish_sha, synthetic_email}
    REDACTIONS.update(forbidden_values)
    nonce = uuid.uuid4().hex[:10]
    network = f"rcv2-snapshot-net-{nonce}"
    database = f"rcv2-snapshot-db-{nonce}"
    redis = f"rcv2-snapshot-redis-{nonce}"
    temp_root = Path(tempfile.mkdtemp(prefix="rcv2-snapshot-recovery-"))
    tree = temp_root / "tree"
    tree.mkdir()
    runtime_logs = temp_root / "runtime-logs"
    runtime_logs.mkdir()
    log_paths = [
        runtime_logs / "backend-before-kill.log",
        runtime_logs / "backend-after-restart.log",
    ]
    blocker = backend1 = backend2 = None
    created_network = created_database = created_redis = False
    phase = "EVIDENCE_DIRECTORY_CREATED"
    failure_code: str | None = None
    evidence_finalized = False

    run_directory.mkdir(parents=True, exist_ok=False)
    try:
        commit, git_tree, inventory = extract_clean_head(tree)
        result["source"] = {
            "commit": commit,
            "tree": git_tree,
            "inventory_sha256": inventory,
            "production_boot_jar_sha256": None,
        }
        phase = "SOURCE_ARCHIVE_BOUND"
        boot_jar, boot_jar_sha256 = build_production_boot_jar(tree)
        result["source"]["production_boot_jar_sha256"] = boot_jar_sha256
        phase = "PRODUCTION_BOOT_JAR_BUILT"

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
            "-v", "ON_ERROR_STOP=1", "-c", "CREATE EXTENSION IF NOT EXISTS postgis",
        ])
        migrate(tree, network, database, password)
        database_port = docker_port(database, "5432/tcp")
        redis_port = docker_port(redis, "6379/tcp")
        phase = "INFRASTRUCTURE_READY"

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
        phase = "SOURCE_SEEDED"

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
        phase = "INSERT_BLOCKER_READY"

        backend1, backend1_port = spawn_backend(
            tree, boot_jar, database_port, redis_port, password, jwt_secret,
            "rcv2-distance-recovery-worker-1", log_paths[0],
            reconciliation_enabled=True,
        )
        phase = "BACKEND_BEFORE_KILL_SPAWNED"
        wait_backend(backend1_port)
        phase = "BACKEND_BEFORE_KILL_HEALTHY"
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
        phase = "BACKEND_BLOCKED_DURING_INSERT"

        reap_process(backend1, signal.SIGKILL)
        if backend1.returncode != -signal.SIGKILL:
            raise ContractFailure("EXACT_JVM_KILL_NOT_CONFIRMED")
        result["exact_sigkill_confirmed"] = True
        phase = "EXACT_JVM_SIGKILL_CONFIRMED"
        blocker_terminated = psql(database, password, """
            SELECT pg_terminate_backend(pid) FROM pg_stat_activity
            WHERE application_name = 'rcv2-distance-recovery-blocker'
        """)
        if blocker_terminated != "t":
            raise ContractFailure("BLOCKER_DB_BACKEND_NOT_TERMINATED")
        try:
            blocker.wait(timeout=10)
        except subprocess.TimeoutExpired as failure:
            raise ContractFailure("BLOCKER_PROCESS_NOT_REAPED") from failure
        phase = "BLOCKER_RELEASED_AND_REAPED"

        wait(
            lambda: int(psql(database, password, """
                SELECT count(*) FROM pg_stat_activity
                WHERE application_name = 'rcv2-distance-recovery-worker-1'
            """)),
            lambda count: count == 0,
            30,
            "KILLED_WORKER_DB_SESSION_REMAINED_AFTER_BLOCKER_RELEASE",
        )
        phase = "KILLED_WORKER_DB_SESSION_DISAPPEARED"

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
        phase = "KILLED_TRANSACTION_ROLLBACK_AND_ZERO_SNAPSHOT_CONFIRMED"

        backend2, backend2_port = spawn_backend(
            tree, boot_jar, database_port, redis_port, password, jwt_secret,
            "rcv2-distance-recovery-worker-2", log_paths[1],
            reconciliation_enabled=True,
        )
        phase = "BACKEND_AFTER_RESTART_SPAWNED"
        wait_backend(backend2_port)
        phase = "BACKEND_AFTER_RESTART_HEALTHY"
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
        phase = "RECOVERY_ASSERTIONS_PASSED"
        result.update({
            "status": "PASS",
            "error_code": None,
            "source_after_kill": source_after_kill,
            "snapshots_after_kill": snapshots_after_kill,
            "recovered_snapshot": recovered,
        })
    except ContractFailure as failure:
        failure_code = failure.code
    except subprocess.TimeoutExpired:
        failure_code = "CHILD_PROCESS_REAP_TIMEOUT"
    except Exception:
        failure_code = "UNEXPECTED_RUNNER_FAILURE"
    finally:
        result["phase_reached"] = phase
        cleanup = result["cleanup"]
        cleanup["backend_before_reaped"] = reap_process(backend1)
        cleanup["backend_after_reaped"] = reap_process(backend2)
        cleanup["blocker_reaped"] = reap_process(blocker)
        cleanup["database_removed"] = remove_container(database, created_database)
        cleanup["redis_removed"] = remove_container(redis, created_redis)
        cleanup["network_removed"] = remove_network(network, created_network)

        try:
            summaries = log_summary(log_paths)
        except OSError:
            summaries = {"unrestricted_logs_stored": False, "logs": []}
            failure_code = "LOG_SUMMARY_FAILED"
        try:
            privacy_scan(log_paths, forbidden_values)
        except (ContractFailure, OSError):
            failure_code = "PRIVACY_SCAN_FAILED"
        shutil.rmtree(temp_root, ignore_errors=True)
        cleanup["temporary_directory_removed"] = not temp_root.exists()
        if not all(cleanup.values()) and failure_code is None:
            failure_code = "CLEANUP_INCOMPLETE"
        if failure_code is not None:
            result["status"] = "FAIL"
            result["error_code"] = failure_code
        try:
            write_and_seal_evidence(
                run_directory, result, summaries, forbidden_values
            )
            evidence_finalized = True
        except Exception:
            result["status"] = "FAIL"

    if not evidence_finalized or result["status"] != "PASS":
        print("Distance snapshot recovery contract: FAIL", file=sys.stderr)
        return 1
    print("Distance snapshot recovery contract: PASS")
    return 0


def run_startup_smoke() -> int:
    if RAW_ROOT.exists():
        print("Production boot-jar startup smoke: REFUSED (RAW_003_ROOT_EXISTS)")
        return 2
    password = secrets.token_urlsafe(24)
    jwt_secret = base64.b64encode(secrets.token_bytes(32)).decode()
    REDACTIONS.update({password, jwt_secret})
    nonce = uuid.uuid4().hex[:10]
    network = f"rcv2-snapshot-smoke-net-{nonce}"
    database = f"rcv2-snapshot-smoke-db-{nonce}"
    redis = f"rcv2-snapshot-smoke-redis-{nonce}"
    temp_root = Path(tempfile.mkdtemp(prefix="rcv2-snapshot-smoke-"))
    tree = temp_root / "tree"
    tree.mkdir()
    log_path = temp_root / "production-boot.log"
    backend = None
    created_network = created_database = created_redis = False
    passed = False
    commit = boot_jar_sha256 = ""

    try:
        commit, _, _ = extract_clean_head(tree)
        boot_jar, boot_jar_sha256 = build_production_boot_jar(tree)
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
            "-v", "ON_ERROR_STOP=1", "-c", "CREATE EXTENSION IF NOT EXISTS postgis",
        ])
        migrate(tree, network, database, password)
        backend, backend_port = spawn_backend(
            tree,
            boot_jar,
            docker_port(database, "5432/tcp"),
            docker_port(redis, "6379/tcp"),
            password,
            jwt_secret,
            "rcv2-distance-recovery-startup-smoke",
            log_path,
            reconciliation_enabled=False,
        )
        wait_backend(backend_port)
        passed = True
    except Exception:
        passed = False
    finally:
        backend_reaped = reap_process(backend, allow_sigkill=False)
        database_removed = remove_container(database, created_database)
        redis_removed = remove_container(redis, created_redis)
        network_removed = remove_network(network, created_network)
        try:
            privacy_scan([log_path], {password, jwt_secret})
        except (ContractFailure, OSError):
            passed = False
        shutil.rmtree(temp_root, ignore_errors=True)
        passed = passed and all((
            backend_reaped,
            database_removed,
            redis_removed,
            network_removed,
            not temp_root.exists(),
            not RAW_ROOT.exists(),
        ))

    if not passed:
        print("Production boot-jar startup smoke: FAIL", file=sys.stderr)
        return 1
    print(
        "Production boot-jar startup smoke: PASS "
        f"commit={commit} bootJarSha256={boot_jar_sha256} cleanup=true raw003=false"
    )
    return 0


def main() -> int:
    if sys.argv[1:] == ["--startup-smoke"]:
        return run_startup_smoke()
    if sys.argv[1:]:
        print("Usage: distance_snapshot_recovery_contract_v3.py [--startup-smoke]")
        return 2
    return run_one_shot()


if __name__ == "__main__":
    raise SystemExit(main())
