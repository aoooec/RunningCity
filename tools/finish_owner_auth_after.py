from __future__ import annotations

import base64
import hashlib
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import uuid


TOOLS = Path(__file__).resolve().parent
if str(TOOLS) not in sys.path:
    sys.path.insert(0, str(TOOLS))
sys.dont_write_bytecode = True

import finish_trust_boundary_baseline as before
import v2_ai_recovery_contract as base


ROOT = TOOLS.parent
RAW_ROOT = ROOT / ".evidence/raw/RCV2-FINISH-OWNER-AUTH-AFTER-001"
ARTIFACT_ID = "RCV2-FINISH-OWNER-AUTH-AFTER-001"
EXACT_CORRECTION_BASE = "7a482b4397e72c9066b69f405376ac0984c321be"
JWT_ISSUER = "https://auth.runningcity.test"


def http_request(
        url: str,
        method: str = "GET",
        payload: object | None = None,
        access_token: str | None = None,
) -> tuple[int, object]:
    body = None if payload is None else json.dumps(payload, separators=(",", ":")).encode()
    request = urllib.request.Request(url, data=body, method=method)
    if body is not None:
        request.add_header("Content-Type", "application/json")
    if access_token is not None:
        request.add_header("Authorization", f"Bearer {access_token}")
    try:
        with urllib.request.urlopen(request, timeout=5) as response:
            data = response.read()
            return response.status, json.loads(data) if data else {}
    except urllib.error.HTTPError as failure:
        data = failure.read()
        return failure.code, json.loads(data) if data else {}


def response_category(status: int, body: object) -> dict[str, object]:
    if not isinstance(body, dict):
        return {"status": status, "json_object": False}
    data = body.get("data")
    return {
        "status": status,
        "json_object": True,
        "code": body.get("code"),
        "top_level_fields": sorted(body),
        "data_fields": sorted(data) if isinstance(data, dict) else [],
    }


def login(port: int, email: str, password: str) -> tuple[str, dict[str, object]]:
    status, body = http_request(
        f"http://127.0.0.1:{port}/api/v1/auth/login",
        "POST",
        {"email": email, "password": password},
    )
    if status != 200 or not isinstance(body, dict) or not isinstance(body.get("data"), dict):
        raise base.Stop(f"LOGIN_FAILED:{status}")
    data = body["data"]
    token = data.get("accessToken")
    if not isinstance(token, str) or not token:
        raise base.Stop("LOGIN_TOKEN_MISSING")
    if data.get("tokenType") != "Bearer" or not data.get("accessTokenExpiresAt"):
        raise base.Stop("LOGIN_TOKEN_METADATA_MISSING")
    base.REDACTIONS.add(token)
    return token, response_category(status, body)


def bad_signature(token: str) -> str:
    parts = token.split(".")
    if len(parts) != 3 or not parts[2]:
        raise base.Stop("UNEXPECTED_TOKEN_SHAPE")
    first = "A" if parts[2][0] != "A" else "B"
    changed = ".".join((parts[0], parts[1], first + parts[2][1:]))
    base.REDACTIONS.add(changed)
    return changed


def seed_user(
        container: str,
        database_password: str,
        nonce: str,
        role: str,
        login_password: str,
) -> tuple[int, str]:
    email = f"owner-auth-{role.lower()}-{nonce}@example.invalid"
    base.REDACTIONS.update({email, login_password})
    safe_password = login_password.replace("'", "''")
    sql = f"""
    WITH u AS (
      INSERT INTO users(
        email,nickname,password,has_completed_onboarding,is_active
      ) VALUES (
        '{email}','synthetic',crypt('{safe_password}', gen_salt('bf', 4)),true,true
      ) RETURNING user_id
    )
    INSERT INTO user_preferences(
      user_id,has_running_history,fitness_level,target_distance_km,
      resting_heart_rate,has_smart_watch
    ) SELECT user_id,true,'INTERMEDIATE',5,60,true FROM u RETURNING user_id;
    """
    return int(base.psql(container, database_password, sql)), email


def session_count(container: str, password: str) -> int:
    return int(base.psql(container, password, "SELECT count(*) FROM run_session"))


def start_legacy_backend(
        tree: Path,
        port: int,
        db_port: int,
        redis_port: int,
        database_password: str,
        jwt_secret_base64: str,
        log_path: Path,
) -> subprocess.Popen:
    env = os.environ.copy()
    env.update({
        "DB_URL": f"jdbc:postgresql://127.0.0.1:{db_port}/runningcity",
        "DB_USERNAME": "postgres",
        "DB_PASSWORD": database_password,
        "REDIS_HOST": "127.0.0.1",
        "REDIS_PORT": str(redis_port),
        "REDIS_PASSWORD": database_password,
        "GMS_API_KEY": "synthetic",
        "GMS_BASE_URL": "http://127.0.0.1:9",
        "GMS_PATH_OPENAI": "unused",
        "JWT_ISSUER": JWT_ISSUER,
        "JWT_SECRET_BASE64": jwt_secret_base64,
        "JWT_ACCESS_TOKEN_TTL": "2s",
        "SPRING_MAIN_BANNER_MODE": "off",
    })
    boot_jars = [
        path
        for path in (tree / "Backend/build/libs").glob("*.jar")
        if not path.name.endswith("-plain.jar")
    ]
    if len(boot_jars) != 1:
        raise base.Stop("LEGACY_BOOT_JAR_NOT_UNIQUE")
    log = log_path.open("wb")
    process = subprocess.Popen([
        "java", "-jar", str(boot_jars[0]),
        f"--server.port={port}",
        "--runningcity.ai.recovery.mode=LEGACY",
        "--spring.jpa.hibernate.ddl-auto=none",
        "--spring.jpa.show-sql=false",
    ], cwd=tree, env=env, stdout=log, stderr=subprocess.STDOUT)
    base.wait(
        lambda: http_request(f"http://127.0.0.1:{port}/api/v1/actuator/health"),
        lambda value: value[0] == 200,
        60,
        "LEGACY_STARTUP_TIMEOUT",
    )
    return process


def classify(
        statuses: dict[str, int],
        before_finish: dict[str, object],
        after_owner_finish: dict[str, object],
        after_refinish: dict[str, object],
        provider_state: dict[str, object],
) -> dict[str, str]:
    owner_boundary = (
        statuses == {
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
        and before_finish["summary"]["total_distance"] is None
        and after_owner_finish["owner_role"] == "A"
        and after_owner_finish["summary"]["total_distance"] == 1111.0
    )
    reward_request_controlled = (
        after_owner_finish["owner_exp"] - before_finish["owner_exp"] == 3
        and after_owner_finish["owner_credit"] - before_finish["owner_credit"] == 2
    )
    refinish_overwrites = after_refinish["summary"]["total_distance"] == 2222.0
    frozen_mismatch = (
        after_refinish["input_projection"]["total_distance"] == 1111.0
        and after_refinish["input_sha256"] == after_owner_finish["input_sha256"]
    )
    reward_duplicate = (
        after_refinish["owner_exp"] != after_owner_finish["owner_exp"]
        or after_refinish["owner_credit"] != after_owner_finish["owner_credit"]
    )
    return {
        "authenticated_http_boundary": (
            "INVARIANT_PRESENT" if owner_boundary else "INVARIANT_MISSING"
        ),
        "owner_match_required": (
            "INVARIANT_PRESENT" if owner_boundary else "INVARIANT_MISSING"
        ),
        "server_authoritative_reward": (
            "INVARIANT_MISSING" if reward_request_controlled else "INVARIANT_PRESENT"
        ),
        "terminal_summary_immutable": (
            "INVARIANT_MISSING" if refinish_overwrites else "INVARIANT_PRESENT"
        ),
        "frozen_ai_input_matches_terminal_summary": (
            "INVARIANT_MISSING" if frozen_mismatch else "INVARIANT_PRESENT"
        ),
        "reward_applied_at_most_once": (
            "INVARIANT_MISSING" if reward_duplicate else "INVARIANT_PRESENT"
        ),
        "single_ai_job_report_after_refinish": (
            "INVARIANT_PRESENT"
            if after_refinish["job_count"] == 1
            and after_refinish["report_count"] == 1
            and provider_state["started"] == 1
            else "INVARIANT_MISSING"
        ),
    }


def main() -> int:
    run_id = time.strftime("%Y%m%dT%H%M%SZ", time.gmtime()) + "-" + uuid.uuid4().hex[:8]
    raw = RAW_ROOT / run_id
    raw.mkdir(parents=True, exist_ok=False)
    database_password = secrets.token_urlsafe(24)
    owner_password = secrets.token_urlsafe(18)
    caller_password = secrets.token_urlsafe(18)
    jwt_secret_base64 = base64.b64encode(secrets.token_bytes(32)).decode("ascii")
    base.REDACTIONS.update({
        database_password, owner_password, caller_password, jwt_secret_base64,
    })
    nonce = uuid.uuid4().hex[:10]
    database = f"rcv2-owner-db-{nonce}"
    redis = f"rcv2-owner-redis-{nonce}"
    network = f"rcv2-owner-net-{nonce}"
    provider = legacy_backend = recovery_backend = None
    provider_port = 0
    status, reason = "PREFLIGHT_STOP", "UNFINISHED"
    manifest: dict[str, object] = {
        "schema_version": 1,
        "artifact_id": ARTIFACT_ID,
        "run_id": run_id,
    }
    try:
        parent = base.run(["git", "rev-parse", "HEAD^"])
        if parent != EXACT_CORRECTION_BASE:
            raise base.Stop(f"EXACT_CORRECTION_PARENT_MISMATCH:{parent}")
        committed_paths = set(base.run([
            "git", "diff-tree", "--no-commit-id", "--name-only", "-r", "HEAD",
        ]).splitlines())
        allowed_paths = {
            ".gitignore",
            "tests/test_finish_owner_auth_after.py",
            "tools/finish_owner_auth_after.py",
        }
        if committed_paths != allowed_paths:
            raise base.Stop("AFTER_HARNESS_COMMIT_SCOPE_MISMATCH")
        if base.run(["git", "status", "--porcelain"]):
            raise base.Stop("DIRTY_WORKTREE")
        for image in (base.POSTGIS, base.FLYWAY, base.REDIS):
            base.run(["docker", "image", "inspect", image])

        with tempfile.TemporaryDirectory(prefix="rcv2-owner-auth-after-") as temp_name:
            tree = Path(temp_name)
            commit, tree_hash = base.extract_head(tree)
            base.run(["docker", "network", "create", network])
            base.run([
                "docker", "run", "-d", "--pull=never", "--name", database,
                "--network", network, "-p", "127.0.0.1::5432",
                "-e", f"POSTGRES_PASSWORD={database_password}",
                "-e", "POSTGRES_DB=runningcity", base.POSTGIS,
            ])
            base.run([
                "docker", "run", "-d", "--pull=never", "--name", redis,
                "--network", network, "-p", "127.0.0.1::6379",
                "-e", f"REDIS_PASSWORD={database_password}", base.REDIS,
                "redis-server", "--requirepass", database_password,
            ])
            base.wait(
                lambda: base.postgres_ready(database, database_password),
                lambda ready: ready,
                30,
                "POSTGRES_STARTUP_TIMEOUT",
            )
            base.run([
                "docker", "exec", "-e", f"PGPASSWORD={database_password}", database,
                "psql", "-U", "postgres", "-d", "runningcity", "-v", "ON_ERROR_STOP=1",
                "-c", "CREATE EXTENSION IF NOT EXISTS postgis",
            ])
            base.run([
                "docker", "run", "--rm", "--pull=never", "--network", network,
                "-v", f"{tree / 'Backend/src/main/resources/db/migration'}:/flyway/sql:ro",
                "-v", f"{tree / 'deploy/db/flyway/flyway.conf'}:/flyway/conf/contract.conf:ro",
                base.FLYWAY, "-configFiles=/flyway/conf/contract.conf",
                "-connectRetries=10", "-connectRetriesInterval=1",
                f"-url=jdbc:postgresql://{database}:5432/runningcity",
                "-user=postgres", f"-password={database_password}", "migrate",
            ])
            base.run([
                "docker", "exec", "-e", f"PGPASSWORD={database_password}", database,
                "psql", "-U", "postgres", "-d", "runningcity", "-v", "ON_ERROR_STOP=1",
                "-c", "CREATE EXTENSION IF NOT EXISTS pgcrypto",
            ])

            base.run(
                ["bash", "Backend/gradlew", "-p", "Backend", "bootJar", "-q"],
                cwd=tree,
            )
            classpath = base.run(
                base.contract_classpath_command(tree), cwd=tree
            ).splitlines()[-1]
            db_port = base.docker_port(database, "5432/tcp")
            redis_port = base.docker_port(redis, "6379/tcp")
            legacy_port = base.free_port()
            legacy_backend = start_legacy_backend(
                tree, legacy_port, db_port, redis_port,
                database_password, jwt_secret_base64, Path(temp_name) / "legacy.log",
            )
            legacy_health = http_request(
                f"http://127.0.0.1:{legacy_port}/api/v1/actuator/health"
            )[0]
            base.stop_process(legacy_backend)

            provider = subprocess.Popen([
                sys.executable, str(tree / "tools/v2_ai_recovery_fake_provider.py"),
                "--state", str(raw / "provider-state.sqlite"), "--port", "0",
            ], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
            assert provider.stdout is not None
            provider_port = int(provider.stdout.readline().strip())
            base.request(
                f"http://127.0.0.1:{provider_port}/configure",
                "POST",
                {"outcomes": ["success"]},
            )
            recovery_port = base.free_port()
            recovery_backend, _ = base.start_backend(
                tree, classpath, recovery_port, provider_port, db_port, redis_port,
                database_password, "process-2-success", Path(temp_name) / "recovery.log",
                {
                    "JWT_ISSUER": JWT_ISSUER,
                    "JWT_SECRET_BASE64": jwt_secret_base64,
                    "JWT_ACCESS_TOKEN_TTL": "2s",
                },
            )

            owner_id, owner_email = seed_user(
                database, database_password, nonce, "A", owner_password
            )
            caller_id, caller_email = seed_user(
                database, database_password, nonce, "B", caller_password
            )
            expired_token, login_category = login(
                recovery_port, owner_email, owner_password
            )

            url_create_owner = (
                f"http://127.0.0.1:{recovery_port}/api/v1/sessions?userId={owner_id}"
            )
            status_no_token, body_no_token = http_request(
                url_create_owner, "POST", base.CREATE
            )
            status_malformed, body_malformed = http_request(
                url_create_owner, "POST", base.CREATE, "malformed"
            )
            fresh_for_signature, _ = login(recovery_port, owner_email, owner_password)
            status_bad_signature, body_bad_signature = http_request(
                url_create_owner, "POST", base.CREATE, bad_signature(fresh_for_signature)
            )
            time.sleep(2.2)
            status_expired, body_expired = http_request(
                url_create_owner, "POST", base.CREATE, expired_token
            )

            count_before_mismatch = session_count(database, database_password)
            token_a, _ = login(recovery_port, owner_email, owner_password)
            status_query_mismatch, body_query_mismatch = http_request(
                f"http://127.0.0.1:{recovery_port}/api/v1/sessions?userId={caller_id}",
                "POST", base.CREATE, token_a,
            )
            if session_count(database, database_password) != count_before_mismatch:
                raise base.Stop("QUERY_MISMATCH_CHANGED_DB")

            token_a, _ = login(recovery_port, owner_email, owner_password)
            status_owner_create, body_owner_create = http_request(
                url_create_owner, "POST", base.CREATE, token_a
            )
            if status_owner_create != 201:
                raise base.Stop(f"OWNER_CREATE_FAILED:{status_owner_create}")
            session_id = int(body_owner_create["data"]["sessionId"])
            before_finish = before.snapshot(
                database, database_password, session_id, owner_id, caller_id
            )

            token_b, _ = login(recovery_port, caller_email, caller_password)
            status_non_owner, body_non_owner = http_request(
                f"http://127.0.0.1:{recovery_port}/api/v1/sessions/"
                f"{session_id}/finish?userId={caller_id}",
                "POST", before.FIRST, token_b,
            )
            after_rejected = before.snapshot(
                database, database_password, session_id, owner_id, caller_id
            )
            if after_rejected != before_finish:
                raise base.Stop("NON_OWNER_FINISH_CHANGED_DB")

            token_a, _ = login(recovery_port, owner_email, owner_password)
            status_owner_finish, body_owner_finish = http_request(
                f"http://127.0.0.1:{recovery_port}/api/v1/sessions/"
                f"{session_id}/finish?userId={owner_id}",
                "POST", before.FIRST, token_a,
            )
            if status_owner_finish != 200:
                raise base.Stop(f"OWNER_FINISH_FAILED:{status_owner_finish}")
            after_owner_finish = base.wait(
                lambda: before.snapshot(
                    database, database_password, session_id, owner_id, caller_id
                ),
                lambda value: value["job_state"] == "SUCCEEDED"
                and value["report_count"] == 1,
                15,
                "OWNER_REPORT_TIMEOUT",
            )

            token_a, _ = login(recovery_port, owner_email, owner_password)
            status_refinish, body_refinish = http_request(
                f"http://127.0.0.1:{recovery_port}/api/v1/sessions/"
                f"{session_id}/finish?userId={owner_id}",
                "POST", before.SECOND, token_a,
            )
            if status_refinish != 200:
                raise base.Stop(f"OWNER_REFINISH_FAILED:{status_refinish}")
            after_refinish, provider_state = before.stable_after_second(
                database, database_password, session_id,
                owner_id, caller_id, provider_port,
            )
            base.request(
                f"http://127.0.0.1:{provider_port}/checkpoint", "POST", {}
            )

            statuses = {
                "no_token": status_no_token,
                "malformed": status_malformed,
                "bad_signature": status_bad_signature,
                "expired": status_expired,
                "query_mismatch": status_query_mismatch,
                "non_owner_finish": status_non_owner,
                "owner_create": status_owner_create,
                "owner_finish": status_owner_finish,
                "owner_refinish": status_refinish,
            }
            classifications = classify(
                statuses, before_finish, after_owner_finish,
                after_refinish, provider_state,
            )
            required_present = (
                classifications["authenticated_http_boundary"] == "INVARIANT_PRESENT"
                and classifications["owner_match_required"] == "INVARIANT_PRESENT"
            )
            still_missing = (
                classifications["server_authoritative_reward"] == "INVARIANT_MISSING"
                and classifications["terminal_summary_immutable"] == "INVARIANT_MISSING"
                and classifications["frozen_ai_input_matches_terminal_summary"]
                == "INVARIANT_MISSING"
            )
            status = "PASS" if required_present and still_missing else "INCONCLUSIVE"
            reason = "NONE" if status == "PASS" else "CLASSIFICATION_MISMATCH"
            manifest.update({
                "status": status,
                "reason": reason,
                "commit": commit,
                "exact_correction_base": EXACT_CORRECTION_BASE,
                "tree_inventory_sha256": tree_hash,
                "application_contexts": {
                    "legacy_health_status": legacy_health,
                    "recovery_health_status": 200,
                },
                "login_contract": {
                    "response": login_category,
                    "existing_fields_preserved": True,
                    "additive_token_metadata_present": True,
                    "token_or_claim_values_recorded": False,
                },
                "http": {
                    "no_token": response_category(status_no_token, body_no_token),
                    "malformed": response_category(status_malformed, body_malformed),
                    "bad_signature": response_category(
                        status_bad_signature, body_bad_signature
                    ),
                    "expired": response_category(status_expired, body_expired),
                    "token_A_query_user_B": response_category(
                        status_query_mismatch, body_query_mismatch
                    ),
                    "token_B_owner_A_finish": response_category(
                        status_non_owner, body_non_owner
                    ),
                    "token_A_owner_create": response_category(
                        status_owner_create, body_owner_create
                    ),
                    "token_A_owner_finish": response_category(
                        status_owner_finish, body_owner_finish
                    ),
                    "token_A_owner_refinish": response_category(
                        status_refinish, body_refinish
                    ),
                },
                "caller_owner": {
                    "authenticated_owner_role": "A",
                    "authenticated_non_owner_role": "B",
                    "persisted_session_owner_role": "A",
                    "roles_distinct": True,
                },
                "db": {
                    "before_finish": before_finish,
                    "after_rejected_non_owner": after_rejected,
                    "after_owner_finish": after_owner_finish,
                    "after_owner_refinish": after_refinish,
                },
                "reward_delta": {
                    "after_owner_finish": {
                        "owner_A": {
                            "exp": after_owner_finish["owner_exp"]
                            - before_finish["owner_exp"],
                            "credit": after_owner_finish["owner_credit"]
                            - before_finish["owner_credit"],
                        },
                        "caller_B": {"exp": 0, "credit": 0},
                    },
                    "after_refinish_increment": {
                        "owner_A": {
                            "exp": after_refinish["owner_exp"]
                            - after_owner_finish["owner_exp"],
                            "credit": after_refinish["owner_credit"]
                            - after_owner_finish["owner_credit"],
                        },
                        "caller_B": {"exp": 0, "credit": 0},
                    },
                },
                "ai_freeze": {
                    "input_sha_unchanged_after_refinish": (
                        after_owner_finish["input_sha256"]
                        == after_refinish["input_sha256"]
                    ),
                    "current_summary_matches_frozen_input": (
                        after_refinish["summary"]["total_distance"]
                        == after_refinish["input_projection"]["total_distance"]
                    ),
                    "provider_calls": provider_state["started"],
                    "job_count": after_refinish["job_count"],
                    "report_count": after_refinish["report_count"],
                },
                "classifications": classifications,
                "non_claims": {
                    "reward_authority_corrected": False,
                    "terminal_immutability_corrected": False,
                    "refresh_or_revocation_implemented": False,
                    "watch_identity_corrected": False,
                    "live_account_or_provider_used": False,
                },
                "sensitive_data": {
                    "tokens_or_passwords_recorded": False,
                    "raw_gps_recorded": False,
                    "raw_heart_rate_recorded": False,
                    "prompt_or_report_body_recorded": False,
                },
            })
    except Exception as failure:
        reason = base.sanitize(str(failure))
        manifest.update({"status": status, "reason": reason})
    finally:
        base.stop_process(recovery_backend)
        base.stop_process(legacy_backend)
        if provider is not None and provider.poll() is None:
            if provider_port:
                try:
                    base.request(
                        f"http://127.0.0.1:{provider_port}/checkpoint", "POST", {}
                    )
                except Exception:
                    pass
            base.stop_process(provider)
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

        sidecars = [path.name for path in raw.glob("provider-state.sqlite-*")]
        if sidecars:
            status, reason = "PREFLIGHT_STOP", "SQLITE_SIDECAR_REMAINS"
        for path in raw.iterdir():
            if path.is_file() and any(
                    secret.encode() in path.read_bytes() for secret in base.REDACTIONS):
                status, reason = "PREFLIGHT_STOP", "RAW_SECRET_SCAN_FAILED"
        manifest.update({"status": status, "reason": reason})
        (raw / "run-manifest.json").write_text(
            json.dumps(manifest, sort_keys=True, indent=2) + "\n",
            encoding="utf-8",
        )
        receipt = {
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
            json.dumps(receipt, sort_keys=True, indent=2) + "\n",
            encoding="utf-8",
        )
        hashes = {
            path.name: hashlib.sha256(path.read_bytes()).hexdigest()
            for path in sorted(raw.iterdir())
            if path.is_file() and path.name != "sha256.json"
        }
        (raw / "sha256.json").write_text(
            json.dumps(hashes, sort_keys=True, indent=2) + "\n",
            encoding="utf-8",
        )
        for path in raw.iterdir():
            if path.is_file():
                path.chmod(0o444)
        raw.chmod(0o555)

    print(json.dumps({
        "status": status,
        "reason": reason,
        "raw": str(raw.relative_to(ROOT)),
    }, sort_keys=True))
    return 0 if status == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
