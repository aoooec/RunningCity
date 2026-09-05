from __future__ import annotations

import hashlib
import hmac
import base64
import json
import os
from pathlib import Path
import secrets
import shutil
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
RAW_ROOT = ROOT / ".evidence/raw/RCV2-AI-RECOVERY-001"
POSTGIS = "postgis/postgis@sha256:7d7925e334fceb6079c0a5d150e925f192cde2cf1dd78767ca843e2996d39829"
FLYWAY = "flyway/flyway@sha256:66c0278f4398dd46b84d4108919a015b6ca03657a3d44ff2b349ad0602ace956"
REDIS = "redis@sha256:e7723ff73d963f5cc6d9c4643ea3d989527a402a319239054e9472a7fb9219a2"
REDACTIONS: set[str] = set()


class Stop(RuntimeError):
    pass


def run(args: list[str], *, cwd: Path = ROOT, env: dict[str, str] | None = None) -> str:
    value = subprocess.run(args, cwd=cwd, env=env, text=True,
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if value.returncode:
        raise Stop(f"COMMAND_FAILED:{args[0]}:{sanitize(value.stdout[-400:])}")
    return value.stdout.strip()


def sanitize(value: str) -> str:
    for secret in REDACTIONS:
        value = value.replace(secret, "[REDACTED]")
    return value


def free_port() -> int:
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def request(
    url: str,
    method: str = "GET",
    payload: object | None = None,
    bearer: str | None = None,
) -> tuple[int, object]:
    body = None if payload is None else json.dumps(payload, separators=(",", ":")).encode()
    req = urllib.request.Request(url, data=body, method=method)
    if body is not None:
        req.add_header("Content-Type", "application/json")
    if bearer is not None:
        req.add_header("Authorization", f"Bearer {bearer}")
    try:
        with urllib.request.urlopen(req, timeout=5) as response:
            data = response.read()
            return response.status, json.loads(data) if data else {}
    except urllib.error.HTTPError as failure:
        data = failure.read()
        return failure.code, json.loads(data) if data else {}


def wait(observe, accept, seconds: float, reason: str):
    deadline, last = time.monotonic() + seconds, None
    while time.monotonic() < deadline:
        try:
            last = observe()
            if accept(last):
                return last
        except (OSError, urllib.error.URLError, json.JSONDecodeError):
            pass
        time.sleep(0.1)
    raise Stop(f"{reason}:{last!r}")


def extract_head(target: Path) -> tuple[str, str]:
    commit = run(["git", "rev-parse", "HEAD"])
    archive = subprocess.Popen(["git", "archive", "--format=tar", commit], cwd=ROOT,
                               stdout=subprocess.PIPE)
    assert archive.stdout is not None
    with tarfile.open(fileobj=archive.stdout, mode="r|") as stream:
        for member in stream:
            resolved = (target / member.name).resolve()
            if target.resolve() not in resolved.parents and resolved != target.resolve():
                raise Stop("UNSAFE_ARCHIVE_ENTRY")
            stream.extract(member, target)
    if archive.wait() != 0:
        raise Stop("GIT_ARCHIVE_FAILED")
    inventory = hashlib.sha256()
    for path in sorted(item for item in target.rglob("*") if item.is_file()):
        inventory.update(path.relative_to(target).as_posix().encode() + b"\0")
        inventory.update(hashlib.sha256(path.read_bytes()).digest())
    return commit, inventory.hexdigest()


def docker_port(container: str, internal: str) -> int:
    return int(run(["docker", "port", container, internal]).rsplit(":", 1)[1])


def contract_classpath_command(tree: Path) -> list[str]:
    return [
        "bash", "Backend/gradlew", "-p", "Backend", "-I",
        str((tree / "tools/v2_ai_recovery_contract.init.gradle").resolve()),
        "printAiRecoveryContractClasspath", "-q",
    ]


def psql(container: str, password: str, sql: str) -> str:
    return run(["docker", "exec", "-e", f"PGPASSWORD={password}", container,
                "psql", "-U", "postgres", "-d", "runningcity", "-Atqc", sql])


def postgres_ready(container: str, password: str) -> bool:
    probe = subprocess.run(
        ["docker", "exec", "-e", f"PGPASSWORD={password}", container,
         "psql", "-h", container, "-p", "5432", "-U", "postgres",
         "-d", "runningcity", "-Atqc", "SELECT 1"],
        stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True,
    )
    return probe.returncode == 0 and probe.stdout.strip() == "1"


def db_snapshot(container: str, password: str, session_id: int) -> dict[str, object]:
    sql = f"""
    SELECT jsonb_build_object(
      'session_finalized', EXISTS(SELECT 1 FROM run_session WHERE session_id={session_id} AND end_time IS NOT NULL),
      'inputs', (SELECT count(*) FROM ai_generation_input WHERE session_id={session_id}),
      'jobs', (SELECT count(*) FROM ai_generation_job WHERE session_id={session_id}),
      'state', (SELECT state FROM ai_generation_job WHERE session_id={session_id}),
      'attempt_count', COALESCE((SELECT attempt_count FROM ai_generation_job WHERE session_id={session_id}),0),
      'attempts', COALESCE((SELECT jsonb_agg(jsonb_build_object('no',a.attempt_no,'outcome',a.outcome,'calls',a.provider_call_count) ORDER BY a.attempt_no) FROM ai_generation_attempt a JOIN ai_generation_job j ON j.job_id=a.job_id WHERE j.session_id={session_id}),'[]'::jsonb),
      'reports', (SELECT count(*) FROM run_ai_report WHERE session_id={session_id})
    )::text;
    """
    return json.loads(psql(container, password, sql))


def seed_user(container: str, password: str, nonce: str) -> int:
    sql = f"""
    WITH u AS (
      INSERT INTO users(email,nickname,has_completed_onboarding,is_active)
      VALUES ('contract-{nonce}@example.invalid','synthetic',true,true) RETURNING user_id
    ) INSERT INTO user_preferences(user_id,has_running_history,fitness_level,target_distance_km,resting_heart_rate,has_smart_watch)
      SELECT user_id,true,'INTERMEDIATE',5,60,true FROM u RETURNING user_id;
    """
    return int(psql(container, password, sql))


def synthetic_access_token(user_id: int, issuer: str, secret_base64: str) -> str:
    def segment(value: object) -> str:
        encoded = json.dumps(value, separators=(",", ":"), sort_keys=True).encode()
        return base64.urlsafe_b64encode(encoded).rstrip(b"=").decode()

    now = int(time.time())
    unsigned = ".".join((
        segment({"alg": "HS256", "typ": "JWT"}),
        segment({"exp": now + 600, "iat": now, "iss": issuer, "sub": str(user_id)}),
    ))
    signature = hmac.new(
        base64.b64decode(secret_base64), unsigned.encode(), hashlib.sha256
    ).digest()
    return unsigned + "." + base64.urlsafe_b64encode(signature).rstrip(b"=").decode()


CREATE = {"baseId": None, "deviceType": "PHONE", "type": "NORMAL"}
FINISH = {
    "startTime": 946771200000, "endTime": 946773000000,
    "cadenceRecords": [], "heartRateRecords": [],
    "rewards": None,
    "gpsPoints": [
        {"seq": 1, "latitude": 37.0, "longitude": 127.0, "altitude": 0,
         "speed": 2.7, "createdAt": 946771200000},
        {"seq": 2, "latitude": 37.0001, "longitude": 127.0001, "altitude": 0,
         "speed": 2.8, "createdAt": 946773000000},
    ],
    "summary": {"totalSteps": 5200, "totalDistance": 5000, "totalCalories": 310,
                "avgHeartRate": 148, "duration": 1800, "avgCadence": 168,
                "avgPace": 360, "elevation": 12},
}


def finish_payload(session_id: int) -> dict[str, object]:
    return {**FINISH, "clientSecretKey": f"synthetic-contract-key-{session_id}"}


def finish_run(port: int, user_id: int, bearer: str) -> tuple[int, object]:
    status, created = request(f"http://127.0.0.1:{port}/api/v1/sessions?userId={user_id}",
                              "POST", CREATE, bearer)
    if status != 201:
        raise Stop(f"CREATE_FAILED:{status}")
    session_id = int(created["data"]["sessionId"])
    status, finished = request(
        f"http://127.0.0.1:{port}/api/v1/sessions/{session_id}/finish?userId={user_id}",
        "POST", finish_payload(session_id), bearer,
    )
    if status != 200:
        raise Stop(f"FINISH_FAILED:{status}")
    return session_id, finished


def start_backend(tree: Path, classpath: str, port: int, provider_port: int,
                  db_port: int, redis_port: int, password: str, profile: str,
                  log_path: Path, auth: dict[str, str],
                  overrides: dict[str, str] | None = None) -> tuple[subprocess.Popen, object]:
    env = os.environ.copy()
    env.update({
        "DB_URL": f"jdbc:postgresql://127.0.0.1:{db_port}/runningcity",
        "DB_USERNAME": "postgres", "DB_PASSWORD": password,
        "REDIS_HOST": "127.0.0.1", "REDIS_PORT": str(redis_port), "REDIS_PASSWORD": password,
        "GMS_API_KEY": "synthetic", "GMS_BASE_URL": "http://127.0.0.1:9",
        "GMS_PATH_OPENAI": "unused", "CONTRACT_BACKEND_PORT": str(port),
        "CONTRACT_PROVIDER_URL": f"http://127.0.0.1:{provider_port}/generate",
        "SPRING_MAIN_BANNER_MODE": "off",
    })
    env.update(auth)
    if overrides:
        env.update(overrides)
    common = tree / "Backend/src/test/resources/ai-recovery-contract/common.properties"
    selected = tree / f"Backend/src/test/resources/ai-recovery-contract/{profile}.properties"
    log = log_path.open("wb")
    process = subprocess.Popen([
        "java", "-cp", classpath,
        "com.runningcity.report.job.contract.AiRecoveryContractApplication",
        f"--spring.config.additional-location={common},{selected}",
    ], cwd=tree, env=env, stdout=log, stderr=subprocess.STDOUT)
    health = wait(
        lambda: request(f"http://127.0.0.1:{port}/api/v1/actuator/health"),
        lambda value: value[0] == 200, 60, "BACKEND_STARTUP_TIMEOUT",
    )
    return process, health


def stop_process(process: subprocess.Popen | None, sig: int = signal.SIGTERM) -> None:
    if process is None or process.poll() is not None:
        return
    os.kill(process.pid, sig)
    try:
        process.wait(timeout=10)
    except subprocess.TimeoutExpired:
        os.kill(process.pid, signal.SIGKILL)
        process.wait(timeout=5)


def main() -> int:
    run_id = time.strftime("%Y%m%dT%H%M%SZ", time.gmtime()) + "-" + uuid.uuid4().hex[:8]
    raw = RAW_ROOT / run_id
    raw.mkdir(parents=True, exist_ok=False)
    events: list[dict[str, object]] = []
    password = secrets.token_urlsafe(24)
    REDACTIONS.add(password)
    jwt_issuer = "https://ai-recovery.contract.invalid"
    jwt_secret_base64 = base64.b64encode(secrets.token_bytes(32)).decode()
    REDACTIONS.add(jwt_secret_base64)
    auth = {
        "JWT_ISSUER": jwt_issuer,
        "JWT_SECRET_BASE64": jwt_secret_base64,
        "JWT_ACCESS_TOKEN_TTL": "10m",
    }
    nonce = uuid.uuid4().hex[:10]
    database, redis = f"rcv2-ai-db-{nonce}", f"rcv2-ai-redis-{nonce}"
    network = f"rcv2-ai-net-{nonce}"
    provider = backend1 = backend2 = short_backend = None
    status, reason = "STOP", "UNFINISHED"
    try:
        for image in (POSTGIS, FLYWAY, REDIS):
            run(["docker", "image", "inspect", image])
        with tempfile.TemporaryDirectory(prefix="rcv2-ai-contract-") as temp_name:
            tree = Path(temp_name)
            commit, tree_hash = extract_head(tree)
            run(["docker", "network", "create", network])
            run(["docker", "run", "-d", "--pull=never", "--name", database,
                 "--network", network,
                 "-p", "127.0.0.1::5432", "-e", f"POSTGRES_PASSWORD={password}",
                 "-e", "POSTGRES_DB=runningcity", POSTGIS])
            run(["docker", "run", "-d", "--pull=never", "--name", redis,
                 "--network", network,
                 "-p", "127.0.0.1::6379", "-e", f"REDIS_PASSWORD={password}",
                 REDIS, "redis-server", "--requirepass", password])
            wait(lambda: postgres_ready(database, password), lambda ready: ready, 30,
                 "POSTGRES_STARTUP_TIMEOUT")
            run(["docker", "exec", "-e", f"PGPASSWORD={password}", database,
                 "psql", "-U", "postgres", "-d", "runningcity", "-v", "ON_ERROR_STOP=1",
                 "-c", "CREATE EXTENSION IF NOT EXISTS postgis"])
            run(["docker", "run", "--rm", "--pull=never", "--network", network,
                 "-v", f"{tree / 'Backend/src/main/resources/db/migration'}:/flyway/sql:ro",
                 "-v", f"{tree / 'deploy/db/flyway/flyway.conf'}:/flyway/conf/contract.conf:ro",
                 FLYWAY, "-configFiles=/flyway/conf/contract.conf",
                 "-connectRetries=10", "-connectRetriesInterval=1",
                 f"-url=jdbc:postgresql://{database}:5432/runningcity",
                 "-user=postgres", f"-password={password}", "migrate"])
            provider = subprocess.Popen([
                sys.executable, str(tree / "tools/v2_ai_recovery_fake_provider.py"),
                "--state", str(raw / "provider-state.sqlite"), "--port", "0",
            ], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
            assert provider.stdout is not None
            provider_port = int(provider.stdout.readline().strip())
            request(f"http://127.0.0.1:{provider_port}/configure", "POST",
                    {"outcomes": ["stall", "success"]})
            gradle = run(contract_classpath_command(tree), cwd=tree)
            classpath = gradle.splitlines()[-1]
            db_port, redis_port = docker_port(database, "5432/tcp"), docker_port(redis, "6379/tcp")
            user_id = seed_user(database, password, nonce)
            bearer = synthetic_access_token(user_id, jwt_issuer, jwt_secret_base64)
            port1 = free_port()
            backend1, _ = start_backend(tree, classpath, port1, provider_port, db_port,
                                        redis_port, password, "process-1-stall",
                                        raw / "backend-1.log", auth)
            session_id, _ = finish_run(port1, user_id, bearer)
            wait(lambda: request(f"http://127.0.0.1:{provider_port}/state")[1],
                 lambda x: x["started"] == 1 and x["active"] == 1, 10,
                 "FIRST_CALL_NOT_DURABLE")
            killed_pid = backend1.pid
            stop_process(backend1, signal.SIGKILL)
            if backend1.returncode != -signal.SIGKILL:
                raise Stop("EXACT_JVM_KILL_NOT_CONFIRMED")
            before = db_snapshot(database, password, session_id)
            if before["state"] != "PROCESSING" or before["attempt_count"] != 1:
                raise Stop("PRE_RESTART_STATE_MISMATCH")
            port2 = free_port()
            backend2, _ = start_backend(tree, classpath, port2, provider_port, db_port,
                                        redis_port, password, "process-2-success",
                                        raw / "backend-2.log", auth)
            remaining = float(psql(database, password, f"SELECT extract(epoch FROM (lease_expires_at-CURRENT_TIMESTAMP)) FROM ai_generation_job WHERE session_id={session_id}"))
            if remaining < 3:
                raise Stop("INSUFFICIENT_PRE_EXPIRY_SAFETY_MARGIN")
            state_at_health = request(f"http://127.0.0.1:{provider_port}/state")[1]
            at_health = db_snapshot(database, password, session_id)
            if state_at_health["started"] != 1 or at_health["attempt_count"] != 1:
                raise Stop("DUPLICATE_CLAIM_BEFORE_EXPIRY")
            final = wait(lambda: db_snapshot(database, password, session_id),
                         lambda x: x["state"] == "SUCCEEDED", 25,
                         "RESTART_RECOVERY_TIMEOUT")
            if final["inputs"] != 1 or final["jobs"] != 1 or final["reports"] != 1 or final["attempt_count"] != 2:
                raise Stop("RESTART_FINAL_COUNT_MISMATCH")
            if [item["outcome"] for item in final["attempts"]] != ["LEASE_EXPIRED", "SUCCEEDED"]:
                raise Stop("RESTART_ATTEMPT_OUTCOME_MISMATCH")
            manual_url = f"http://127.0.0.1:{port2}/api/v1/report/{session_id}/ai?userId={user_id}"
            first_manual, body1 = request(manual_url, "POST", None, bearer)
            second_manual, body2 = request(manual_url, "POST", None, bearer)
            if first_manual != 200 or second_manual != 200 or body1 != body2:
                raise Stop("STORED_MANUAL_RESPONSE_MISMATCH")
            events.append({"scenario": "restart", "killed_pid": killed_pid,
                           "lease_margin_seconds": round(remaining, 3), "final": final})

            # Separate short-timeout profile: prove connection close and later executor recovery.
            stop_process(backend2)
            request(f"http://127.0.0.1:{provider_port}/release", "POST", {})
            request(f"http://127.0.0.1:{provider_port}/configure", "POST",
                    {"outcomes": ["timeout", "success", "blank", "server_5xx", "server_5xx", "server_5xx", "permanent"]})
            short_port = free_port()
            short_backend, _ = start_backend(
                tree, classpath, short_port, provider_port, db_port, redis_port, password,
                "process-2-success", raw / "backend-short.log", auth,
                {"CONTRACT_WORKER_ID": "contract-short", "CONTRACT_MAX_ATTEMPTS": "3",
                 "CONTRACT_POLL_INTERVAL": "100ms", "CONTRACT_BACKOFF_1": "200ms",
                 "CONTRACT_BACKOFF_2": "400ms",
                 "SPRING_APPLICATION_JSON": json.dumps({"runningcity":{"ai":{"recovery":{
                     "worker-id":"contract-short","provider-timeout":"250ms","lease-duration":"2s"}}}})},
            )
            timeout_session, _ = finish_run(short_port, user_id, bearer)
            timeout_final = wait(lambda: db_snapshot(database, password, timeout_session),
                                 lambda x: x["state"] == "SUCCEEDED", 12,
                                 "TIMEOUT_EXECUTOR_DID_NOT_RECOVER")
            if timeout_final["attempt_count"] != 2:
                raise Stop("TIMEOUT_ATTEMPT_BOUND_MISMATCH")
            events.append({"scenario": "timeout_then_success", "final": timeout_final})

            blank_session, _ = finish_run(short_port, user_id, bearer)
            blank = wait(lambda: db_snapshot(database, password, blank_session),
                         lambda x: x["state"] == "FAILED_FINAL", 8, "BLANK_FINAL_TIMEOUT")
            events.append({"scenario": "blank", "final": blank})
            retry_session, _ = finish_run(short_port, user_id, bearer)
            retry_final = wait(lambda: db_snapshot(database, password, retry_session),
                               lambda x: x["state"] == "FAILED_FINAL", 10,
                               "RETRY_EXHAUSTION_TIMEOUT")
            if retry_final["attempt_count"] != 3:
                raise Stop("RETRY_NOT_BOUNDED")
            events.append({"scenario": "retry_exhaustion", "final": retry_final})
            permanent_session, _ = finish_run(short_port, user_id, bearer)
            permanent = wait(lambda: db_snapshot(database, password, permanent_session),
                             lambda x: x["state"] == "FAILED_FINAL", 8,
                             "PERMANENT_FINAL_TIMEOUT")
            events.append({"scenario": "permanent", "final": permanent})

            provider_state = request(f"http://127.0.0.1:{provider_port}/state")[1]
            request(f"http://127.0.0.1:{provider_port}/checkpoint", "POST", {})
            manifest = {"schema_version": 1, "artifact_id": "RCV2-AI-RECOVERY-001",
                        "run_id": run_id, "status": "PASS", "commit": commit,
                        "tree_inventory_sha256": tree_hash,
                        "flyway_connection_retry": {"retries": 10, "interval_seconds": 1},
                        "local_timing_profiles": {
                            "restart": {"provider_timeout_ms": 5000, "lease_ms": 15000},
                            "short_timeout": {"provider_timeout_ms": 250, "lease_ms": 2000}},
                        "events": events, "provider_state": provider_state,
                        "claim_boundary": "AT_LEAST_ONCE_BOUNDED_NOT_EXACTLY_ONCE"}
            (raw / "run-manifest.json").write_text(
                json.dumps(manifest, sort_keys=True, indent=2) + "\n", encoding="utf-8"
            )
            status, reason = "PASS", "NONE"
    except Exception as failure:
        reason = sanitize(str(failure))
    finally:
        stop_process(short_backend)
        stop_process(backend2)
        stop_process(backend1)
        if provider is not None and provider.poll() is None:
            try:
                request(f"http://127.0.0.1:{provider_port}/checkpoint", "POST", {})
            except Exception:
                pass
            stop_process(provider)
        for container in (database, redis):
            subprocess.run(["docker", "rm", "-f", container], stdout=subprocess.DEVNULL,
                           stderr=subprocess.DEVNULL)
        subprocess.run(["docker", "network", "rm", network],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        sidecars = [path.name for path in raw.glob("provider-state.sqlite-*")]
        if sidecars:
            status, reason = "STOP", "SQLITE_SIDECAR_REMAINS"
        for path in raw.iterdir():
            if path.is_file() and any(secret.encode() in path.read_bytes() for secret in REDACTIONS):
                status, reason = "STOP", "RAW_SECRET_SCAN_FAILED"
        receipt = {"status": status, "reason": reason,
                   "containers_removed": all(subprocess.run(
                       ["docker", "inspect", name], stdout=subprocess.DEVNULL,
                       stderr=subprocess.DEVNULL).returncode != 0 for name in (database, redis)),
                   "network_removed": subprocess.run(
                       ["docker", "network", "inspect", network],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
                   ).returncode != 0}
        (raw / "cleanup-receipt.json").write_text(
            json.dumps(receipt, sort_keys=True, indent=2) + "\n", encoding="utf-8"
        )
        hashes = {}
        for path in sorted(item for item in raw.iterdir() if item.is_file()):
            if path.name != "sha256.json":
                hashes[path.name] = hashlib.sha256(path.read_bytes()).hexdigest()
        (raw / "sha256.json").write_text(
            json.dumps(hashes, sort_keys=True, indent=2) + "\n", encoding="utf-8"
        )
        for path in raw.iterdir():
            if path.is_file():
                path.chmod(0o444)
        raw.chmod(0o555)
    print(json.dumps({"status": status, "reason": reason,
                      "raw": str(raw.relative_to(ROOT))}, sort_keys=True))
    return 0 if status == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
