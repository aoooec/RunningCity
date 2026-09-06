from __future__ import annotations

import argparse
import base64
import hashlib
import hmac
import html
import json
import os
from pathlib import Path
import secrets
import shutil
import signal
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid


ROOT = Path(__file__).resolve().parents[1]
RAW_ROOT = ROOT / ".evidence/raw/RCV2-43-45-JOURNEY-001"
SCREENSHOT_ROOT = ROOT / "output/playwright/RCV2-43-45-SCREENSHOT-001"
POSTGIS = "postgis/postgis@sha256:7d7925e334fceb6079c0a5d150e925f192cde2cf1dd78767ca843e2996d39829"
FLYWAY = "flyway/flyway@sha256:66c0278f4398dd46b84d4108919a015b6ca03657a3d44ff2b349ad0602ace956"
REDIS = "redis@sha256:e7723ff73d963f5cc6d9c4643ea3d989527a402a319239054e9472a7fb9219a2"
REDACTIONS: set[str] = set()


class Stop(RuntimeError):
    pass


def sanitize(value: str) -> str:
    for secret in REDACTIONS:
        value = value.replace(secret, "[REDACTED]")
    return value


def run(
    args: list[str],
    *,
    cwd: Path = ROOT,
    env: dict[str, str] | None = None,
) -> str:
    value = subprocess.run(
        args,
        cwd=cwd,
        env=env,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )
    if value.returncode:
        raise Stop(f"COMMAND_FAILED:{args[0]}:{sanitize(value.stdout[-500:])}")
    return value.stdout.strip()


def free_port() -> int:
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def request(url: str) -> tuple[int, object]:
    try:
        with urllib.request.urlopen(url, timeout=2) as response:
            body = response.read()
            if not body:
                return response.status, {}
            try:
                return response.status, json.loads(body)
            except json.JSONDecodeError:
                return response.status, body.decode("utf-8", errors="replace")
    except urllib.error.HTTPError as failure:
        body = failure.read()
        return failure.code, json.loads(body) if body else {}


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


def docker_port(container: str, internal: str) -> int:
    return int(run(["docker", "port", container, internal]).rsplit(":", 1)[1])


def psql(container: str, password: str, sql: str) -> str:
    return run([
        "docker", "exec", "-e", f"PGPASSWORD={password}", container,
        "psql", "-U", "postgres", "-d", "runningcity", "-Atqc", sql,
    ])


def postgres_ready(container: str, password: str) -> bool:
    probe = subprocess.run(
        [
            "docker", "exec", "-e", f"PGPASSWORD={password}", container,
            "psql", "-U", "postgres", "-d", "runningcity", "-Atqc", "SELECT 1",
        ],
        stdout=subprocess.PIPE,
        stderr=subprocess.DEVNULL,
        text=True,
    )
    return probe.returncode == 0 and probe.stdout.strip() == "1"


def seed_user(container: str, password: str, nonce: str) -> int:
    sql = f"""
    WITH u AS (
      INSERT INTO users(email,nickname,has_completed_onboarding,is_active)
      VALUES ('journey-{nonce}@example.invalid','synthetic',true,true)
      RETURNING user_id
    )
    INSERT INTO user_preferences(
      user_id,has_running_history,fitness_level,target_distance_km,
      resting_heart_rate,has_smart_watch
    ) SELECT user_id,true,'INTERMEDIATE',5,60,true FROM u
    RETURNING user_id;
    """
    return int(psql(container, password, sql))


def synthetic_access_token(user_id: int, issuer: str, secret_base64: str) -> str:
    def segment(value: object) -> str:
        encoded = json.dumps(value, separators=(",", ":"), sort_keys=True).encode()
        return base64.urlsafe_b64encode(encoded).rstrip(b"=").decode()

    now = int(time.time())
    unsigned = ".".join((
        segment({"alg": "HS256", "typ": "JWT"}),
        segment({"exp": now + 3_600, "iat": now, "iss": issuer, "sub": str(user_id)}),
    ))
    signature = hmac.new(
        base64.b64decode(secret_base64), unsigned.encode(), hashlib.sha256
    ).digest()
    return unsigned + "." + base64.urlsafe_b64encode(signature).rstrip(b"=").decode()


def start_backend(
    classpath: str,
    port: int,
    db_port: int,
    redis_port: int,
    password: str,
    user_id: int,
    auth: dict[str, str],
    log_path: Path,
    worker_id: str,
) -> subprocess.Popen:
    env = os.environ.copy()
    env.update({
        "DB_URL": f"jdbc:postgresql://127.0.0.1:{db_port}/runningcity",
        "DB_USERNAME": "postgres",
        "DB_PASSWORD": password,
        "REDIS_HOST": "127.0.0.1",
        "REDIS_PORT": str(redis_port),
        "REDIS_PASSWORD": password,
        "GMS_API_KEY": "synthetic",
        "GMS_BASE_URL": "http://127.0.0.1:9",
        "GMS_PATH_OPENAI": "unused",
        "CONTRACT_BACKEND_PORT": str(port),
        "CONTRACT_USER_ID": str(user_id),
        "CONTRACT_WORKER_ID": worker_id,
        "SPRING_MAIN_BANNER_MODE": "off",
    })
    env.update(auth)
    log = log_path.open("ab")
    process = subprocess.Popen(
        [
            "java", "-cp", classpath,
            "com.runningcity.e2e.CoachingJourneyContractApplication",
            "--spring.config.additional-location=classpath:coaching-e2e.properties",
        ],
        cwd=ROOT,
        env=env,
        stdout=log,
        stderr=subprocess.STDOUT,
    )
    wait(
        lambda: backend_health(process, port),
        lambda value: value[0] == 200,
        60,
        "BACKEND_STARTUP_TIMEOUT",
    )
    return process


def backend_health(process: subprocess.Popen, port: int) -> tuple[int, object]:
    if process.poll() is not None:
        raise Stop(f"BACKEND_EXITED:{process.returncode}")
    return request(f"http://127.0.0.1:{port}/api/v1/actuator/health")


def stop_process(process: subprocess.Popen | None, sig: int = signal.SIGTERM) -> None:
    if process is None or process.poll() is not None:
        return
    os.kill(process.pid, sig)
    try:
        process.wait(timeout=10)
    except subprocess.TimeoutExpired:
        os.kill(process.pid, signal.SIGKILL)
        process.wait(timeout=5)


def database_summary(container: str, password: str) -> dict[str, object]:
    sql = """
    SELECT jsonb_build_object(
      'sessions', (SELECT count(*) FROM run_session WHERE end_time IS NOT NULL),
      'jobs_by_state', (SELECT jsonb_object_agg(state,n) FROM (
        SELECT state,count(*) n FROM ai_generation_job
        WHERE job_type='RUN_COACHING_V1' GROUP BY state ORDER BY state
      ) s),
      'reflection_terminals', (SELECT jsonb_object_agg(reflection_terminal_reason,n)
        FROM (SELECT reflection_terminal_reason,count(*) n FROM run_session
              WHERE reflection_terminal_reason IS NOT NULL
              GROUP BY reflection_terminal_reason ORDER BY reflection_terminal_reason) r),
      'evaluations', (SELECT jsonb_object_agg(outcome,n) FROM (
        SELECT outcome,count(*) n FROM run_coaching_mission_evaluation
        GROUP BY outcome ORDER BY outcome
      ) e),
      'decisions', (SELECT jsonb_object_agg(decision_type,n) FROM (
        SELECT decision_type,count(*) n FROM run_coaching_proposal_decision
        GROUP BY decision_type ORDER BY decision_type
      ) d),
      'report_only_maintains', (SELECT count(*) FROM run_coaching_report_only_maintain_action),
      'provider_calls', (SELECT jsonb_object_agg(scenario_key,call_count)
        FROM rcv2_e2e_provider_state)
    )::text;
    """
    return json.loads(psql(container, password, sql))


def validate_screenshot_evidence(directory: Path) -> dict[str, object]:
    manifest_path = directory / "manifest.json"
    if not manifest_path.is_file():
        raise Stop("SCREENSHOT_MANIFEST_MISSING")
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    captures = manifest.get("captures")
    if not isinstance(captures, list) or not captures:
        raise Stop("SCREENSHOT_CAPTURE_LIST_EMPTY")
    required = {
        "id", "file", "screen", "state", "route", "entry_condition",
        "user_action", "expected_result", "classification", "artifact_group",
        "review_group", "proves",
    }
    seen: set[str] = set()
    for capture in captures:
        if not isinstance(capture, dict) or not required.issubset(capture):
            raise Stop("SCREENSHOT_MANIFEST_SHAPE_INVALID")
        filename = capture["file"]
        if not isinstance(filename, str):
            raise Stop("SCREENSHOT_FILENAME_INVALID")
        relative_file = Path(filename)
        if (relative_file.is_absolute() or ".." in relative_file.parts
                or relative_file.suffix != ".png" or filename in seen):
            raise Stop("SCREENSHOT_FILENAME_INVALID")
        seen.add(filename)
        artifact_group = capture["artifact_group"]
        expected_directory = {
            "PRODUCT_INTRO": "product-intro",
            "PRODUCT_VALIDATION": "product-validation",
        }.get(artifact_group)
        if expected_directory is None or relative_file.parent != Path(expected_directory):
            raise Stop("SCREENSHOT_ARTIFACT_GROUP_INVALID")
        if capture["review_group"] not in {"PRODUCT_STATE", "QA_ERROR_STATE"}:
            raise Stop("SCREENSHOT_REVIEW_GROUP_INVALID")
        if not (directory / filename).is_file():
            raise Stop("SCREENSHOT_FILE_MISSING")
    return manifest


def write_screenshot_index(directory: Path, manifest: dict[str, object]) -> None:
    cards: dict[str, list[str]] = {"PRODUCT_INTRO": [], "PRODUCT_VALIDATION": []}
    for capture in sorted(manifest["captures"], key=lambda item: str(item["id"])):
        assert isinstance(capture, dict)
        cards[str(capture["artifact_group"])].append(f"""
        <article>
          <img src="{html.escape(str(capture['file']))}" alt="{html.escape(str(capture['screen']))}">
          <div class="copy">
            <h2>{html.escape(str(capture['id']))} · {html.escape(str(capture['screen']))}</h2>
            <p><b>{html.escape(str(capture['classification']))}</b> · {html.escape(str(capture['review_group']))} · {html.escape(str(capture['state']))}</p>
            <p><code>{html.escape(str(capture['route']))}</code></p>
            <p>{html.escape(str(capture['proves']))}</p>
            <details><summary>진입·행동·기대 결과</summary>
              <p>{html.escape(str(capture['entry_condition']))}</p>
              <p>{html.escape(str(capture['user_action']))}</p>
              <p>{html.escape(str(capture['expected_result']))}</p>
            </details>
          </div>
        </article>""")
    sections = []
    for group, title, description in (
        (
            "PRODUCT_INTRO",
            "제품 소개 캡처",
            "정상 데이터가 있는 대표 사용자 흐름과 주요 제품 화면입니다.",
        ),
        (
            "PRODUCT_VALIDATION",
            "제품 검증 캡처",
            "처리 중, 재시도, 오류, 측정 누락, 빈 상태와 호환성 확인 화면입니다.",
        ),
    ):
        sections.append(
            f'<section><h2>{title}</h2><p>{description}</p>'
            f'<div class="grid">{"".join(cards[group])}</div></section>'
        )
    capture_count = sum(len(group) for group in cards.values())
    document = f"""<!doctype html>
<html lang="ko"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>RunningCity UI evidence catalog</title>
<style>
body{{margin:0;background:#111827;color:#e5faff;font:15px/1.5 system-ui,sans-serif}}
header{{position:sticky;top:0;z-index:1;padding:20px;background:#111827ee;border-bottom:1px solid #22d3ee}}
main{{padding:20px}}section{{margin:0 0 36px}}.grid{{display:grid;grid-template-columns:repeat(auto-fit,minmax(340px,1fr));gap:20px}}
article{{overflow:hidden;border:1px solid #397081;border-radius:16px;background:#1d2a3b}}
img{{display:block;width:100%;height:620px;object-fit:contain;object-position:top;background:#182230}}
.copy{{padding:16px}}h1,h2{{margin:0 0 8px}}section>h2{{color:#67e8f9}}p{{margin:6px 0}}code{{color:#67e8f9}}
</style></head><body><header><h1>RunningCity UI evidence catalog</h1>
<p>Pixel 7 · synthetic data only · {capture_count} captures · actual OpenAI calls 0</p></header>
<main>{''.join(sections)}</main></body></html>"""
    (directory / "index.html").write_text(document, encoding="utf-8")


def main(screenshot_evidence: bool = False) -> int:
    run_id = time.strftime("%Y%m%dT%H%M%SZ", time.gmtime()) + "-" + uuid.uuid4().hex[:8]
    raw = RAW_ROOT / run_id
    raw.mkdir(parents=True, exist_ok=False)
    screenshot_dir = SCREENSHOT_ROOT / run_id if screenshot_evidence else None
    if screenshot_dir is not None:
        screenshot_dir.mkdir(parents=True, exist_ok=False)
    password = secrets.token_urlsafe(24)
    jwt_issuer = "https://coaching-journey.contract.invalid"
    jwt_secret_base64 = base64.b64encode(secrets.token_bytes(32)).decode()
    REDACTIONS.update({password, jwt_secret_base64})
    auth = {
        "JWT_ISSUER": jwt_issuer,
        "JWT_SECRET_BASE64": jwt_secret_base64,
        "JWT_ACCESS_TOKEN_TTL": "1h",
    }
    nonce = uuid.uuid4().hex[:10]
    database = f"rcv2-journey-db-{nonce}"
    redis = f"rcv2-journey-redis-{nonce}"
    network = f"rcv2-journey-net-{nonce}"
    backend_process = frontend_process = browser_process = None
    backend_port = frontend_port = None
    restart_seen = False
    restart_snapshot: dict[str, object] | None = None
    status, reason = "STOP", "UNFINISHED"
    try:
        if run(["git", "status", "--porcelain"]):
            raise Stop("WORKTREE_NOT_CLEAN")
        commit = run(["git", "rev-parse", "HEAD"])
        for image in (POSTGIS, FLYWAY, REDIS):
            run(["docker", "image", "inspect", image])

        run(["docker", "network", "create", network])
        run([
            "docker", "run", "-d", "--pull=never", "--name", database,
            "--network", network, "-p", "127.0.0.1::5432",
            "-e", f"POSTGRES_PASSWORD={password}", "-e", "POSTGRES_DB=runningcity",
            POSTGIS,
        ])
        run([
            "docker", "run", "-d", "--pull=never", "--name", redis,
            "--network", network, "-p", "127.0.0.1::6379",
            "-e", f"REDIS_PASSWORD={password}", REDIS,
            "redis-server", "--requirepass", password,
        ])
        wait(lambda: postgres_ready(database, password), lambda ready: ready, 30,
             "POSTGRES_STARTUP_TIMEOUT")
        run([
            "docker", "exec", "-e", f"PGPASSWORD={password}", database,
            "psql", "-U", "postgres", "-d", "runningcity", "-v", "ON_ERROR_STOP=1",
            "-c", "CREATE EXTENSION IF NOT EXISTS postgis",
        ])
        run([
            "docker", "run", "--rm", "--pull=never", "--network", network,
            "-v", f"{ROOT / 'Backend/src/main/resources/db/migration'}:/flyway/sql:ro",
            "-v", f"{ROOT / 'deploy/db/flyway/flyway.conf'}:/flyway/conf/contract.conf:ro",
            FLYWAY, "-configFiles=/flyway/conf/contract.conf",
            "-connectRetries=10", "-connectRetriesInterval=1",
            f"-url=jdbc:postgresql://{database}:5432/runningcity",
            "-user=postgres", f"-password={password}", "migrate",
        ])
        psql(database, password, """
            CREATE TABLE rcv2_e2e_provider_state (
              scenario_key text PRIMARY KEY,
              call_count integer NOT NULL CHECK (call_count > 0)
            )
            """)
        user_id = seed_user(database, password, nonce)
        bearer = synthetic_access_token(user_id, jwt_issuer, jwt_secret_base64)
        REDACTIONS.add(bearer)
        db_port = docker_port(database, "5432/tcp")
        redis_port = docker_port(redis, "6379/tcp")

        classpath_output = run([
            "bash", "Backend/gradlew", "-p", "Backend", "-I",
            str(ROOT / "tools/v2_coaching_journey_contract.init.gradle"),
            "printCoachingJourneyContractClasspath", "-q",
        ])
        classpath = classpath_output.splitlines()[-1]
        backend_port = free_port()
        backend_process = start_backend(
            classpath, backend_port, db_port, redis_port, password, user_id, auth,
            raw / "backend.log", "coaching-e2e-before-restart",
        )

        frontend_env = os.environ.copy()
        frontend_env["VITE_API_ORIGIN"] = f"http://127.0.0.1:{backend_port}/api/v1"
        build = subprocess.run(
            ["npm", "run", "build"],
            cwd=ROOT / "Frontend",
            env=frontend_env,
            text=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
        )
        (raw / "frontend-build.log").write_text(sanitize(build.stdout), encoding="utf-8")
        if build.returncode:
            raise Stop("FRONTEND_BUILD_FAILED")
        frontend_port = free_port()
        frontend_log = (raw / "frontend.log").open("wb")
        frontend_process = subprocess.Popen(
            [
                sys.executable, "-m", "http.server", str(frontend_port),
                "--bind", "127.0.0.1", "--directory", str(ROOT / "Frontend/dist"),
            ],
            cwd=ROOT,
            stdout=frontend_log,
            stderr=subprocess.STDOUT,
        )
        wait(
            lambda: request(f"http://127.0.0.1:{frontend_port}/"),
            lambda value: value[0] == 200,
            10,
            "FRONTEND_STARTUP_TIMEOUT",
        )

        restart_request = raw / "restart.request"
        restart_ack = raw / "restart.complete"
        browser_env = os.environ.copy()
        browser_env.update({
            "RCV2_E2E_FRONTEND_URL": f"http://127.0.0.1:{frontend_port}",
            "RCV2_E2E_BACKEND_URL": f"http://127.0.0.1:{backend_port}/api/v1",
            "RCV2_E2E_BEARER": bearer,
            "RCV2_E2E_USER_ID": str(user_id),
            "RCV2_E2E_RESTART_REQUEST": str(restart_request),
            "RCV2_E2E_RESTART_ACK": str(restart_ack),
            "RCV2_E2E_ARTIFACT_DIR": str(raw / "playwright-artifacts"),
            "RCV2_E2E_COMMIT": commit,
        })
        if screenshot_dir is not None:
            browser_env.update({
                "RCV2_E2E_SCREENSHOT_EVIDENCE": "1",
                "RCV2_E2E_SCREENSHOT_DIR": str(screenshot_dir),
            })
        browser_log = (raw / "playwright.log").open("wb")
        browser_process = subprocess.Popen(
            ["npx", "playwright", "test", "e2e/coaching-journey.spec.ts"],
            cwd=ROOT / "Frontend",
            env=browser_env,
            stdout=browser_log,
            stderr=subprocess.STDOUT,
        )

        while browser_process.poll() is None:
            if restart_request.exists() and not restart_seen:
                restart_seen = True
                session_id = int(restart_request.read_text(encoding="utf-8").strip())
                stop_process(backend_process, signal.SIGKILL)
                before = json.loads(psql(database, password, f"""
                    SELECT jsonb_build_object(
                      'state', state,
                      'attempt_count', attempt_count,
                      'provider_started', EXISTS(
                        SELECT 1 FROM ai_generation_attempt attempt
                        WHERE attempt.job_id=job.job_id
                          AND provider_call_started_at IS NOT NULL
                      )
                    )::text
                    FROM ai_generation_job job WHERE session_id={session_id}
                    """))
                restart_snapshot = {
                    "killed_process_confirmed": backend_process.returncode == -signal.SIGKILL,
                    "before_restart": before,
                }
                backend_process = start_backend(
                    classpath, backend_port, db_port, redis_port, password, user_id, auth,
                    raw / "backend.log", "coaching-e2e-after-restart",
                )
                restart_ack.write_text("ready\n", encoding="utf-8")
            time.sleep(0.1)

        if browser_process.returncode != 0:
            raise Stop("PLAYWRIGHT_JOURNEY_FAILED")
        if not restart_seen or restart_snapshot is None:
            raise Stop("RESTART_BOUNDARY_NOT_EXERCISED")

        screenshot_manifest = None
        if screenshot_dir is not None:
            screenshot_manifest = validate_screenshot_evidence(screenshot_dir)
            write_screenshot_index(screenshot_dir, screenshot_manifest)

        summary = database_summary(database, password)
        manifest = {
            "schema_version": 1,
            "artifact_id": "RCV2-43-45-JOURNEY-001",
            "run_id": run_id,
            "status": "PASS",
            "commit": commit,
            "browser": {
                "engine": "chromium",
                "project": "chromium-mobile",
                "tests": 1,
                "passed": 1,
                "retries": 0,
            },
            "boundaries": {
                "frontend": "real production Vite build",
                "android": "mocked AndroidBridge terminal callback",
                "backend": "real Spring Boot test-runtime application",
                "database": "disposable PostgreSQL/PostGIS",
                "provider": "deterministic fake ProviderTransport",
            },
            "restart": restart_snapshot,
            "database_summary": summary,
            "actual_openai_calls": 0,
        }
        if screenshot_dir is not None and screenshot_manifest is not None:
            manifest["screenshot_evidence"] = {
                "directory": str(screenshot_dir.relative_to(ROOT)),
                "captures": len(screenshot_manifest["captures"]),
                "manifest_sha256": hashlib.sha256(
                    (screenshot_dir / "manifest.json").read_bytes()
                ).hexdigest(),
            }
        (raw / "run-manifest.json").write_text(
            json.dumps(manifest, ensure_ascii=False, sort_keys=True, indent=2) + "\n",
            encoding="utf-8",
        )
        status, reason = "PASS", "NONE"
    except Exception as failure:
        reason = sanitize(str(failure))
    finally:
        stop_process(browser_process)
        stop_process(frontend_process)
        stop_process(backend_process)
        for container in (database, redis):
            subprocess.run(
                ["docker", "rm", "-f", container],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
        subprocess.run(
            ["docker", "network", "rm", network],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        for path in raw.iterdir():
            if path.is_file():
                content = path.read_bytes()
                matching = [secret for secret in REDACTIONS if secret.encode() in content]
                if matching:
                    redacted = content.decode("utf-8", errors="replace")
                    for secret in matching:
                        redacted = redacted.replace(secret, "[REDACTED]")
                    path.write_text(redacted, encoding="utf-8")
                    if any(secret.encode() in path.read_bytes() for secret in REDACTIONS):
                        status, reason = "STOP", "RAW_SECRET_SCAN_FAILED"
        if screenshot_dir is not None and screenshot_dir.exists():
            manifest_path = screenshot_dir / "manifest.json"
            if (status != "PASS" or not manifest_path.is_file()
                    or any(secret.encode() in manifest_path.read_bytes()
                           for secret in REDACTIONS)):
                status, reason = "STOP", (
                    reason if status != "PASS" else "SCREENSHOT_SECRET_SCAN_FAILED"
                )
                shutil.rmtree(screenshot_dir)
        cleanup = {
            "status": status,
            "reason": reason,
            "containers_removed": all(
                subprocess.run(
                    ["docker", "inspect", name],
                    stdout=subprocess.DEVNULL,
                    stderr=subprocess.DEVNULL,
                ).returncode != 0
                for name in (database, redis)
            ),
            "network_removed": subprocess.run(
                ["docker", "network", "inspect", network],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            ).returncode != 0,
        }
        (raw / "cleanup-receipt.json").write_text(
            json.dumps(cleanup, sort_keys=True, indent=2) + "\n", encoding="utf-8"
        )
        hashes = {
            path.name: hashlib.sha256(path.read_bytes()).hexdigest()
            for path in sorted(raw.iterdir())
            if path.is_file() and path.name != "sha256.json"
        }
        (raw / "sha256.json").write_text(
            json.dumps(hashes, sort_keys=True, indent=2) + "\n", encoding="utf-8"
        )
        for path in raw.iterdir():
            if path.is_file():
                path.chmod(0o444)
        raw.chmod(0o555)
    print(json.dumps({
        "status": status,
        "reason": reason,
        "raw": str(raw.relative_to(ROOT)),
        "screenshots": (
            str(screenshot_dir.relative_to(ROOT))
            if status == "PASS" and screenshot_dir is not None else None
        ),
    }, sort_keys=True))
    return 0 if status == "PASS" else 1


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--screenshot-evidence", action="store_true")
    args = parser.parse_args()
    raise SystemExit(main(args.screenshot_evidence))
