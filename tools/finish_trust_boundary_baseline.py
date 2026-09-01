from __future__ import annotations

import hashlib
import json
from pathlib import Path
import secrets
import subprocess
import sys
import tempfile
import time
import uuid


TOOLS = Path(__file__).resolve().parent
if str(TOOLS) not in sys.path:
    sys.path.insert(0, str(TOOLS))
sys.dont_write_bytecode = True

import v2_ai_recovery_contract as base


ROOT = TOOLS.parent
RAW_ROOT = ROOT / ".evidence/raw/RCV2-FINISH-TRUST-001"
ARTIFACT_ID = "RCV2-FINISH-TRUST-001"
EXACT_BASE = "0d2c5f9e24cf9bbca149b72ad871333b2ff8cfbe"

FIRST = {
    "clientSecretKey": "synthetic-finish-trust-key",
    "startTime": 946771200000,
    "endTime": 946773000000,
    "summary": {
        "totalSteps": 101,
        "totalDistance": 1111.0,
        "totalCalories": 11,
        "avgHeartRate": 121,
        "duration": 601,
        "avgCadence": 151,
        "avgPace": 541,
        "elevation": 3.0,
    },
    "heartRateRecords": [{"seq": 1, "heartRate": 121, "createdAt": 946771200000}],
    "cadenceRecords": [{"seq": 1, "cadence": 151.0, "createdAt": 946771200000}],
    "gpsPoints": [
        {"seq": 1, "latitude": 37.0, "longitude": 127.0, "altitude": 0.0,
         "speed": 2.0, "createdAt": 946771200000},
        {"seq": 2, "latitude": 37.0001, "longitude": 127.0001, "altitude": 0.0,
         "speed": 2.1, "createdAt": 946773000000},
    ],
    "rewards": {"exp": 3, "credit": 2},
}

SECOND = {
    **FIRST,
    "endTime": 946773600000,
    "summary": {
        "totalSteps": 202,
        "totalDistance": 2222.0,
        "totalCalories": 22,
        "avgHeartRate": 122,
        "duration": 1202,
        "avgCadence": 152,
        "avgPace": 542,
        "elevation": 4.0,
    },
    "heartRateRecords": [{"seq": 1, "heartRate": 122, "createdAt": 946771200000}],
    "cadenceRecords": [{"seq": 1, "cadence": 152.0, "createdAt": 946771200000}],
    "gpsPoints": [
        {"seq": 1, "latitude": 36.0, "longitude": 126.0, "altitude": 0.0,
         "speed": 2.2, "createdAt": 946771200000},
        {"seq": 2, "latitude": 36.0001, "longitude": 126.0001, "altitude": 0.0,
         "speed": 2.3, "createdAt": 946773600000},
    ],
    "rewards": {"exp": 1, "credit": 1},
}


def body_category(body: object) -> dict[str, object]:
    if not isinstance(body, dict):
        return {"json_object": False}
    return {
        "json_object": True,
        "success_envelope": body.get("success") is True,
        "has_data": "data" in body,
        "top_level_keys": sorted(body),
    }


def request_shape(payload: dict[str, object]) -> dict[str, object]:
    summary = payload["summary"]
    assert isinstance(summary, dict)
    return {
        "top_level_fields": sorted(payload),
        "summary_fields": sorted(summary),
        "record_counts": {
            "gps": len(payload["gpsPoints"]),
            "cadence": len(payload["cadenceRecords"]),
            "heart_rate": len(payload["heartRateRecords"]),
        },
        "safe_summary_projection": {
            key: summary[key]
            for key in (
                "totalSteps", "totalDistance", "totalCalories", "duration",
                "avgCadence", "avgPace", "elevation",
            )
        },
        "safe_reward_marker": payload["rewards"],
        "omitted_from_evidence": [
            "clientSecretKey", "gps coordinates", "heart-rate values",
            "cadence record values",
        ],
    }


def seed_user(container: str, password: str, nonce: str, role: str) -> int:
    sql = f"""
    WITH u AS (
      INSERT INTO users(email,nickname,has_completed_onboarding,is_active)
      VALUES ('finish-trust-{role.lower()}-{nonce}@example.invalid','synthetic',true,true)
      RETURNING user_id
    )
    INSERT INTO user_preferences(
      user_id,has_running_history,fitness_level,target_distance_km,
      resting_heart_rate,has_smart_watch
    ) SELECT user_id,true,'INTERMEDIATE',5,60,true FROM u RETURNING user_id;
    """
    return int(base.psql(container, password, sql))


def snapshot(container: str, password: str, session_id: int,
             owner_id: int, caller_id: int) -> dict[str, object]:
    sql = f"""
    SELECT jsonb_build_object(
      'owner_id', s.user_id,
      'owner_exp', owner.total_exp,
      'owner_credit', owner.total_credit,
      'caller_exp', caller.total_exp,
      'caller_credit', caller.total_credit,
      'summary', jsonb_build_object(
        'total_steps', s.total_steps,
        'total_distance', s.total_distance,
        'total_calories', s.total_calories,
        'duration', s.duration,
        'avg_cadence', s.avg_cadence,
        'avg_pace', s.avg_pace,
        'elevation', s.elevation
      ),
      'record_counts', jsonb_build_object(
        'gps', (SELECT count(*) FROM gps_points g WHERE g.session_id=s.session_id),
        'cadence', jsonb_array_length(COALESCE(s.cadence_records, '[]'::jsonb)),
        'heart_rate', jsonb_array_length(COALESCE(s.heart_rate_records, '[]'::jsonb))
      ),
      'rewards', s.rewards_meta,
      'input_count', (SELECT count(*) FROM ai_generation_input i WHERE i.session_id=s.session_id),
      'input_sha256', (SELECT canonical_sha256 FROM ai_generation_input i WHERE i.session_id=s.session_id),
      'input_projection', (
        SELECT jsonb_build_object(
          'total_distance', i.canonical_payload->'total_distance_m',
          'duration', i.canonical_payload->'duration_s',
          'avg_pace', i.canonical_payload->'avg_pace_s_per_km',
          'elevation', i.canonical_payload->'elevation_gain_m'
        ) FROM ai_generation_input i WHERE i.session_id=s.session_id
      ),
      'job_count', (SELECT count(*) FROM ai_generation_job j WHERE j.session_id=s.session_id),
      'job_state', (SELECT state FROM ai_generation_job j WHERE j.session_id=s.session_id),
      'report_count', (SELECT count(*) FROM run_ai_report r WHERE r.session_id=s.session_id)
    )::text
    FROM run_session s
    JOIN users owner ON owner.user_id=s.user_id
    CROSS JOIN users caller
    WHERE s.session_id={session_id} AND caller.user_id={caller_id}
      AND owner.user_id={owner_id};
    """
    value = json.loads(base.psql(container, password, sql))
    value["owner_role"] = "A" if value.pop("owner_id") == owner_id else "UNEXPECTED"
    return value


def stable_after_second(container: str, password: str, session_id: int,
                        owner_id: int, caller_id: int,
                        provider_port: int) -> tuple[dict[str, object], dict[str, object]]:
    observed = None
    provider = None
    for _ in range(10):
        observed = snapshot(container, password, session_id, owner_id, caller_id)
        provider = base.request(f"http://127.0.0.1:{provider_port}/state")[1]
        if (observed["summary"]["total_distance"] == 2222.0
                and observed["job_count"] == 1
                and observed["report_count"] == 1
                and provider["started"] == 1):
            time.sleep(0.1)
            continue
        break
    assert observed is not None and provider is not None
    return observed, provider


def classify(before: dict[str, object], first: dict[str, object],
             second: dict[str, object], provider: dict[str, object]) -> dict[str, str]:
    cross_owner = (
        first["owner_role"] == "A"
        and first["summary"]["total_distance"] == 1111.0
    )
    reward_from_client = (
        first["owner_exp"] - before["owner_exp"] == 3
        and first["owner_credit"] - before["owner_credit"] == 2
        and first["caller_exp"] == before["caller_exp"]
        and first["caller_credit"] == before["caller_credit"]
    )
    overwritten = second["summary"]["total_distance"] == 2222.0
    frozen_mismatch = (
        second["input_projection"]["total_distance"] == 1111.0
        and second["summary"]["total_distance"] == 2222.0
        and second["input_sha256"] == first["input_sha256"]
        and second["job_count"] == first["job_count"] == 1
        and second["report_count"] == first["report_count"] == 1
    )
    duplicate_reward = (
        second["owner_exp"] != first["owner_exp"]
        or second["owner_credit"] != first["owner_credit"]
    )
    return {
        "unauthenticated_http_boundary": "INVARIANT_MISSING",
        "owner_match_required": "INVARIANT_MISSING" if cross_owner else "INVARIANT_PRESENT",
        "server_authoritative_reward": "INVARIANT_MISSING" if reward_from_client else "INVARIANT_PRESENT",
        "terminal_summary_immutable": "INVARIANT_MISSING" if overwritten else "INVARIANT_PRESENT",
        "frozen_ai_input_matches_terminal_summary": (
            "INVARIANT_MISSING" if frozen_mismatch else "INVARIANT_PRESENT"
        ),
        "reward_applied_at_most_once": (
            "INVARIANT_MISSING" if duplicate_reward else "INVARIANT_PRESENT"
        ),
        "single_ai_job_report_after_refinish": (
            "INVARIANT_PRESENT"
            if second["job_count"] == 1 and second["report_count"] == 1
            and provider["started"] == 1
            else "INVARIANT_MISSING"
        ),
    }


def main() -> int:
    run_id = time.strftime("%Y%m%dT%H%M%SZ", time.gmtime()) + "-" + uuid.uuid4().hex[:8]
    raw = RAW_ROOT / run_id
    raw.mkdir(parents=True, exist_ok=False)
    password = secrets.token_urlsafe(24)
    base.REDACTIONS.add(password)
    nonce = uuid.uuid4().hex[:10]
    database = f"rcv2-finish-db-{nonce}"
    redis = f"rcv2-finish-redis-{nonce}"
    network = f"rcv2-finish-net-{nonce}"
    provider = backend = None
    provider_port = 0
    status, reason = "PREFLIGHT_STOP", "UNFINISHED"
    manifest: dict[str, object] = {
        "schema_version": 1,
        "artifact_id": ARTIFACT_ID,
        "run_id": run_id,
    }
    try:
        head = base.run(["git", "rev-parse", "HEAD"])
        parent = base.run(["git", "rev-parse", "HEAD^"])
        if parent != EXACT_BASE:
            raise base.Stop(f"EXACT_BASE_PARENT_MISMATCH:{parent}")
        committed_paths = set(base.run([
            "git", "diff-tree", "--no-commit-id", "--name-only", "-r", "HEAD",
        ]).splitlines())
        allowed_paths = {
            ".gitignore",
            "tests/test_finish_trust_boundary_baseline.py",
            "tools/finish_trust_boundary_baseline.py",
        }
        if committed_paths != allowed_paths:
            raise base.Stop("HARNESS_COMMIT_SCOPE_MISMATCH")
        if base.run(["git", "status", "--porcelain"]):
            raise base.Stop("DIRTY_WORKTREE")
        for image in (base.POSTGIS, base.FLYWAY, base.REDIS):
            base.run(["docker", "image", "inspect", image])

        with tempfile.TemporaryDirectory(prefix="rcv2-finish-trust-") as temp_name:
            tree = Path(temp_name)
            commit, tree_hash = base.extract_head(tree)
            base.run(["docker", "network", "create", network])
            base.run([
                "docker", "run", "-d", "--pull=never", "--name", database,
                "--network", network, "-p", "127.0.0.1::5432",
                "-e", f"POSTGRES_PASSWORD={password}", "-e", "POSTGRES_DB=runningcity",
                base.POSTGIS,
            ])
            base.run([
                "docker", "run", "-d", "--pull=never", "--name", redis,
                "--network", network, "-p", "127.0.0.1::6379",
                "-e", f"REDIS_PASSWORD={password}", base.REDIS,
                "redis-server", "--requirepass", password,
            ])
            base.wait(lambda: base.postgres_ready(database, password), lambda ready: ready,
                      30, "POSTGRES_STARTUP_TIMEOUT")
            base.run([
                "docker", "exec", "-e", f"PGPASSWORD={password}", database,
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
                "-user=postgres", f"-password={password}", "migrate",
            ])

            provider = subprocess.Popen([
                sys.executable, str(tree / "tools/v2_ai_recovery_fake_provider.py"),
                "--state", str(raw / "provider-state.sqlite"), "--port", "0",
            ], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
            assert provider.stdout is not None
            provider_port = int(provider.stdout.readline().strip())
            base.request(f"http://127.0.0.1:{provider_port}/configure", "POST",
                         {"outcomes": ["success"]})

            classpath = base.run(base.contract_classpath_command(tree), cwd=tree).splitlines()[-1]
            owner_id = seed_user(database, password, nonce, "A")
            caller_id = seed_user(database, password, nonce, "B")
            port = base.free_port()
            backend, _ = base.start_backend(
                tree, classpath, port, provider_port,
                base.docker_port(database, "5432/tcp"),
                base.docker_port(redis, "6379/tcp"), password,
                "process-2-success", Path(temp_name) / "backend.log",
            )

            create_status, create_body = base.request(
                f"http://127.0.0.1:{port}/api/v1/sessions?userId={owner_id}",
                "POST", base.CREATE,
            )
            if create_status != 201:
                raise base.Stop(f"CREATE_FAILED:{create_status}")
            session_id = int(create_body["data"]["sessionId"])
            before = snapshot(database, password, session_id, owner_id, caller_id)

            first_status, first_body = base.request(
                f"http://127.0.0.1:{port}/api/v1/sessions/{session_id}/finish?userId={caller_id}",
                "POST", FIRST,
            )
            if first_status != 200:
                raise base.Stop(f"FIRST_FINISH_FAILED:{first_status}")
            first = base.wait(
                lambda: snapshot(database, password, session_id, owner_id, caller_id),
                lambda value: value["job_state"] == "SUCCEEDED" and value["report_count"] == 1,
                15, "FIRST_REPORT_TIMEOUT",
            )

            second_status, second_body = base.request(
                f"http://127.0.0.1:{port}/api/v1/sessions/{session_id}/finish?userId={caller_id}",
                "POST", SECOND,
            )
            if second_status != 200:
                raise base.Stop(f"SECOND_FINISH_FAILED:{second_status}")
            second, provider_state = stable_after_second(
                database, password, session_id, owner_id, caller_id, provider_port
            )
            base.request(f"http://127.0.0.1:{provider_port}/checkpoint", "POST", {})

            classifications = classify(before, first, second, provider_state)
            status = (
                "CONFIRMED_DEFECT"
                if any(value == "INVARIANT_MISSING" for value in classifications.values())
                else "NOT_REPRODUCED"
            )
            reason = "NONE"
            manifest.update({
                "status": status,
                "reason": reason,
                "commit": commit,
                "exact_product_base": EXACT_BASE,
                "tree_inventory_sha256": tree_hash,
                "transport": {
                    "loopback_http_only": True,
                    "authorization_header_sent": False,
                    "cookie_sent": False,
                    "caller_identity_source": "userId query parameter",
                },
                "static_boundary": {
                    "controller_passes_request_user_id_to_service": True,
                    "service_finish_receives_request_user_id": True,
                    "repository_finish_receives_request_user_id": False,
                    "repository_selects_persisted_owner_by_session_id": True,
                    "repository_update_has_owner_predicate": False,
                    "reward_source": "request DTO rewards",
                    "reward_recipient": "persisted session owner",
                },
                "requests": {
                    "first": request_shape(FIRST),
                    "second": request_shape(SECOND),
                },
                "http": {
                    "create_as_owner_role_A": {
                        "status": create_status, "body": body_category(create_body),
                    },
                    "first_finish_as_caller_role_B": {
                        "status": first_status, "body": body_category(first_body),
                    },
                    "second_finish_as_caller_role_B": {
                        "status": second_status, "body": body_category(second_body),
                    },
                },
                "db": {"before": before, "after_first": first, "after_second": second},
                "caller_owner": {
                    "request_caller_role": "B",
                    "persisted_session_owner_role": "A",
                    "roles_distinct": True,
                },
                "reward_delta": {
                    "after_first": {
                        "owner_A": {
                            "exp": first["owner_exp"] - before["owner_exp"],
                            "credit": first["owner_credit"] - before["owner_credit"],
                        },
                        "caller_B": {
                            "exp": first["caller_exp"] - before["caller_exp"],
                            "credit": first["caller_credit"] - before["caller_credit"],
                        },
                    },
                    "after_second_increment": {
                        "owner_A": {
                            "exp": second["owner_exp"] - first["owner_exp"],
                            "credit": second["owner_credit"] - first["owner_credit"],
                        },
                        "caller_B": {
                            "exp": second["caller_exp"] - first["caller_exp"],
                            "credit": second["caller_credit"] - first["caller_credit"],
                        },
                    },
                },
                "ai_freeze": {
                    "input_sha_unchanged_after_refinish": (
                        first["input_sha256"] == second["input_sha256"]
                    ),
                    "current_summary_matches_frozen_input": (
                        second["summary"]["total_distance"]
                        == second["input_projection"]["total_distance"]
                    ),
                    "provider_calls": provider_state["started"],
                    "job_count": second["job_count"],
                    "report_count": second["report_count"],
                },
                "classifications": classifications,
                "sensitive_data": {
                    "real_accounts": False,
                    "tokens_or_passwords_recorded": False,
                    "raw_gps_recorded": False,
                    "raw_heart_rate_recorded": False,
                    "prompt_or_report_body_recorded": False,
                },
            })
            (raw / "run-manifest.json").write_text(
                json.dumps(manifest, sort_keys=True, indent=2) + "\n", encoding="utf-8"
            )
    except Exception as failure:
        reason = base.sanitize(str(failure))
        manifest.update({"status": status, "reason": reason})
        if not (raw / "run-manifest.json").exists():
            (raw / "run-manifest.json").write_text(
                json.dumps(manifest, sort_keys=True, indent=2) + "\n", encoding="utf-8"
            )
    finally:
        base.stop_process(backend)
        if provider is not None and provider.poll() is None:
            if provider_port:
                try:
                    base.request(f"http://127.0.0.1:{provider_port}/checkpoint", "POST", {})
                except Exception:
                    pass
            base.stop_process(provider)
        for container in (database, redis):
            subprocess.run(["docker", "rm", "-f", container], stdout=subprocess.DEVNULL,
                           stderr=subprocess.DEVNULL)
        subprocess.run(["docker", "network", "rm", network], stdout=subprocess.DEVNULL,
                       stderr=subprocess.DEVNULL)

        sidecars = [path.name for path in raw.glob("provider-state.sqlite-*")]
        if sidecars:
            status, reason = "PREFLIGHT_STOP", "SQLITE_SIDECAR_REMAINS"
        for path in raw.iterdir():
            if path.is_file() and any(
                    secret.encode() in path.read_bytes() for secret in base.REDACTIONS):
                status, reason = "PREFLIGHT_STOP", "RAW_SECRET_SCAN_FAILED"
        manifest.update({"status": status, "reason": reason})
        (raw / "run-manifest.json").write_text(
            json.dumps(manifest, sort_keys=True, indent=2) + "\n", encoding="utf-8"
        )
        receipt = {
            "status": status,
            "reason": reason,
            "containers_removed": all(
                subprocess.run(["docker", "inspect", name], stdout=subprocess.DEVNULL,
                               stderr=subprocess.DEVNULL).returncode != 0
                for name in (database, redis)
            ),
            "network_removed": subprocess.run(
                ["docker", "network", "inspect", network], stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            ).returncode != 0,
        }
        (raw / "cleanup-receipt.json").write_text(
            json.dumps(receipt, sort_keys=True, indent=2) + "\n", encoding="utf-8"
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
    }, sort_keys=True))
    return 0 if status in {"CONFIRMED_DEFECT", "NOT_REPRODUCED"} else 1


if __name__ == "__main__":
    raise SystemExit(main())
