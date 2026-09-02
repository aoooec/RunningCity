from __future__ import annotations

import base64
import copy
from dataclasses import dataclass
from enum import Enum
import hashlib
import json
import os
from pathlib import Path
import secrets
import signal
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

import v2_ai_recovery_contract as base


ROOT = TOOLS.parent
ARTIFACT_ID = "RCV2-FINISH-ABC-AFTER-003"
PREDECESSOR_ARTIFACT_IDS = frozenset({
    "RCV2-FINISH-ABC-AFTER-001",
    "RCV2-FINISH-ABC-AFTER-002",
})
RAW_ROOT = ROOT / ".evidence/raw" / ARTIFACT_ID
EXACT_IMPLEMENTATION_BASE = "c289713a686ea082d0269fcf56266aedd421dfa2"
EXACT_IMPLEMENTATION_TREE = "e3df2752bd5622ea25c25ab08253dccf8d2f79d1"
EXACT_PREDECESSOR_H = "3db19ed917078c26ba85fca6db3be92c849e8c0d"
EXACT_PREDECESSOR_TREE = "d15f059e0cbde53b3b6a4947f0a44b510dd7f8a8"
EXACT_PREDECESSOR_H2 = "701a0a7ec006f9e5bf04856ae55a89e9e34017d1"
EXACT_PREDECESSOR_H2_TREE = "452f0ad1db07d279cb839fd754d3daf88650bea5"
EXACT_PREDECESSOR_H3 = "b0c1f587597bc6ede3ee63f44c8c65e34c51e3d7"
EXACT_PREDECESSOR_H3_TREE = "d7c2363c5f945ff474c5965a1ee778fd89601d49"
ALLOWED_HARNESS_PATHS = frozenset({
    ".gitignore",
    "tests/test_finish_abc_after.py",
    "tools/finish_abc_after.py",
})
ALLOWED_SUCCESSOR_PATHS = frozenset({
    "tests/test_finish_abc_after.py",
    "tools/finish_abc_after.py",
})
ALLOWED_ADDITIVE_PATHS = ALLOWED_HARNESS_PATHS
ALLOWED_H4_PATHS = ALLOWED_HARNESS_PATHS
BOOT_JAR_RELATIVE = Path("build/libs/Backend-1.0-SNAPSHOT.jar")
JWT_ISSUER = "https://auth.runningcity.test"

FORBIDDEN_RAW_KEYS = frozenset({
    "access_token",
    "authorization",
    "client_secret_key",
    "email",
    "gps_points",
    "heart_rate_records",
    "password",
    "prompt",
    "report_body",
    "request_body",
    "response_body",
    "session_id",
    "token",
    "user_id",
})
MANIFEST_TOP_LEVEL = frozenset({
    "artifact_id",
    "classifications",
    "db",
    "environment",
    "http",
    "phase",
    "reason_category",
    "run_id",
    "schema_version",
    "sensitive_data",
    "source",
    "status",
})


CREATE = {"baseId": None, "deviceType": "PHONE", "type": "NORMAL"}
ACCEPTED_FINISH = {
    "clientSecretKey": "synthetic-abc-first",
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
    "heartRateRecords": [
        {"seq": 1, "heartRate": 121, "createdAt": 946771200000},
        {"seq": 2, "heartRate": 122, "createdAt": 946772100000},
    ],
    "cadenceRecords": [
        {"seq": 1, "cadence": 151.0, "createdAt": 946771200000},
        {"seq": 2, "cadence": 152.0, "createdAt": 946772100000},
    ],
    "gpsPoints": [
        {
            "seq": 1,
            "latitude": 37.0,
            "longitude": 127.0,
            "altitude": 0.0,
            "speed": 2.0,
            "createdAt": 946771200000,
        },
        {
            "seq": 2,
            "latitude": 37.0001,
            "longitude": 127.0001,
            "altitude": 0.0,
            "speed": 2.1,
            "createdAt": 946773000000,
        },
    ],
    "rewards": None,
}


class ContractStop(RuntimeError):
    def __init__(self, category: str):
        super().__init__(category)
        self.category = category


class ContractFail(RuntimeError):
    def __init__(self, category: str):
        super().__init__(category)
        self.category = category


@dataclass(frozen=True)
class Classification:
    passed: bool
    failures: tuple[str, ...]


class Step(str, Enum):
    INITIALIZED = "INITIALIZED"
    SOURCE_GUARDS = "SOURCE_GUARDS"
    PINNED_IMAGES = "PINNED_IMAGES"
    ARCHIVE_EXTRACTION = "ARCHIVE_EXTRACTION"
    ARCHIVE_BUILD = "ARCHIVE_BUILD"
    INFRA_START = "INFRA_START"
    POSTGRES_READY = "POSTGRES_READY"
    SCHEMA_V3 = "SCHEMA_V3"
    LEGACY_SEED = "LEGACY_SEED"
    SCHEMA_V4 = "SCHEMA_V4"
    LEGACY_VERIFY = "LEGACY_VERIFY"
    LOOPBACK_PORT_DISCOVERY = "LOOPBACK_PORT_DISCOVERY"
    BOOT_JAR_HEALTH = "BOOT_JAR_HEALTH"
    PROVIDER_START = "PROVIDER_START"
    RECOVERY_BACKEND_START = "RECOVERY_BACKEND_START"
    AUTH_MATRIX = "AUTH_MATRIX"
    REWARD_MATRIX = "REWARD_MATRIX"
    FIRST_APPLY = "FIRST_APPLY"
    RETRY_MATRIX = "RETRY_MATRIX"
    CLASSIFICATION = "CLASSIFICATION"
    CLEANUP = "CLEANUP"
    EVIDENCE_SEAL = "EVIDENCE_SEAL"
    NONE = "NONE"


STEP_ORDER = tuple(step for step in Step if step is not Step.NONE)
STEP_INDEX = {step: index for index, step in enumerate(STEP_ORDER)}


@dataclass
class StepTracker:
    last_completed: Step = Step.INITIALIZED
    current: Step = Step.SOURCE_GUARDS

    def begin(self, step: Step) -> None:
        if step is Step.NONE or STEP_INDEX[step] <= STEP_INDEX[self.last_completed]:
            raise ValueError("step transition must move forward")
        self.current = step

    def complete(self) -> None:
        self.last_completed = self.current

    def observation(self, failed: bool) -> dict[str, str]:
        return {
            "failed_step": self.current.value if failed else Step.NONE.value,
            "last_completed_step": self.last_completed.value,
        }


def exception_outcome(failure: Exception) -> tuple[str, str]:
    if isinstance(failure, ContractFail):
        return "FAIL", failure.category
    if isinstance(failure, ContractStop):
        return "STOP", failure.category
    if isinstance(failure, base.Stop):
        return "STOP", "BASE_HELPER_STOP"
    return "STOP", "UNEXPECTED_EXCEPTION"


def rejected_reward_payloads() -> list[tuple[str, dict[str, object]]]:
    cases = [
        ("reward_empty_object", {}),
        ("reward_zero", {"exp": 0, "credit": 0}),
        ("reward_positive", {"exp": 800, "credit": 40}),
    ]
    result = []
    for name, rewards in cases:
        payload = copy.deepcopy(ACCEPTED_FINISH)
        payload["rewards"] = rewards
        result.append((name, payload))
    return result


def semantic_retry_payload() -> dict[str, object]:
    payload = copy.deepcopy(ACCEPTED_FINISH)
    payload.pop("rewards")
    payload["clientSecretKey"] = "synthetic-abc-retry"
    payload["cadenceRecords"] = list(reversed(payload["cadenceRecords"]))
    payload["heartRateRecords"] = list(reversed(payload["heartRateRecords"]))
    return payload


def different_retry_payload() -> dict[str, object]:
    payload = copy.deepcopy(ACCEPTED_FINISH)
    payload.pop("rewards")
    payload["clientSecretKey"] = "synthetic-abc-different"
    payload["endTime"] = 946773600000
    payload["summary"]["totalDistance"] = 2222.0
    payload["summary"]["duration"] = 1202
    payload["gpsPoints"][0]["speed"] = 2.2
    payload["heartRateRecords"][0]["heartRate"] = 130
    return payload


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


def http_request(
    url: str,
    method: str = "GET",
    payload: object | None = None,
    access_token: str | None = None,
) -> tuple[int, object]:
    body = None if payload is None else json.dumps(
        payload, separators=(",", ":")
    ).encode()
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


def login(port: int, email: str, password: str) -> tuple[str, dict[str, object]]:
    status, body = http_request(
        f"http://127.0.0.1:{port}/api/v1/auth/login",
        "POST",
        {"email": email, "password": password},
    )
    if status != 200 or not isinstance(body, dict) or not isinstance(body.get("data"), dict):
        raise ContractFail("LOGIN_FAILED")
    data = body["data"]
    existing_fields = {"userId", "userNickname", "userCode", "totalexp"}
    if not existing_fields.issubset(data):
        raise ContractFail("LOGIN_EXISTING_FIELDS_MISSING")
    token = data.get("accessToken")
    if not isinstance(token, str) or not token:
        raise ContractFail("LOGIN_TOKEN_MISSING")
    if data.get("tokenType") != "Bearer" or not data.get("accessTokenExpiresAt"):
        raise ContractFail("LOGIN_METADATA_MISSING")
    base.REDACTIONS.add(token)
    category = response_category(status, body)
    category.update({
        "token_observed": True,
        "bearer_type": True,
        "expiration_present": True,
        "existing_fields_present": True,
        "token_value_recorded": False,
    })
    return token, category


def bad_signature(token: str) -> str:
    parts = token.split(".")
    if len(parts) != 3 or not parts[2]:
        raise ContractStop("UNEXPECTED_TOKEN_SHAPE")
    first = "A" if parts[2][0] != "A" else "B"
    changed = ".".join((parts[0], parts[1], first + parts[2][1:]))
    base.REDACTIONS.add(changed)
    return changed


def sha256_file(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def archive_inventory_sha256(tree: Path) -> str:
    digest = hashlib.sha256()
    for path in sorted(item for item in tree.rglob("*") if item.is_file()):
        digest.update(path.relative_to(tree).as_posix().encode() + b"\0")
        digest.update(hashlib.sha256(path.read_bytes()).digest())
    return digest.hexdigest()


def boot_jar_command(port: int) -> list[str]:
    return [
        "java",
        "-jar",
        BOOT_JAR_RELATIVE.as_posix(),
        "--server.address=127.0.0.1",
        f"--server.port={port}",
        "--runningcity.ai.recovery.mode=LEGACY",
        "--spring.jpa.hibernate.ddl-auto=none",
        "--spring.jpa.show-sql=false",
    ]


def backend_environment(
    db_port: int,
    redis_port: int,
    database_password: str,
    jwt_secret_base64: str,
) -> dict[str, str]:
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
        "SERVER_ADDRESS": "127.0.0.1",
        "SPRING_MAIN_BANNER_MODE": "off",
    })
    return env


def start_boot_jar(
    tree: Path,
    port: int,
    db_port: int,
    redis_port: int,
    database_password: str,
    jwt_secret_base64: str,
    log_path: Path,
) -> subprocess.Popen:
    backend_dir = tree / "Backend"
    boot_jar = backend_dir / BOOT_JAR_RELATIVE
    if not boot_jar.is_file():
        raise ContractStop("BOOT_JAR_MISSING")
    jars = sorted((backend_dir / "build/libs").glob("*.jar"))
    if jars != [boot_jar]:
        raise ContractStop("BOOT_JAR_SET_MISMATCH")
    log = log_path.open("wb")
    process = subprocess.Popen(
        boot_jar_command(port),
        cwd=backend_dir,
        env=backend_environment(
            db_port, redis_port, database_password, jwt_secret_base64
        ),
        stdout=log,
        stderr=subprocess.STDOUT,
    )
    try:
        base.wait(
            lambda: http_request(
                f"http://127.0.0.1:{port}/api/v1/actuator/health"
            ),
            lambda value: value[0] == 200,
            60,
            "BOOT_JAR_STARTUP_TIMEOUT",
        )
    except Exception as failure:
        base.stop_process(process)
        raise ContractStop("BOOT_JAR_STARTUP_FAILED") from failure
    return process


def flyway_migrate(
    tree: Path,
    network: str,
    database: str,
    database_password: str,
    target: str | None = None,
) -> None:
    command = [
        "docker",
        "run",
        "--rm",
        "--pull=never",
        "--network",
        network,
        "-v",
        f"{tree / 'Backend/src/main/resources/db/migration'}:/flyway/sql:ro",
        "-v",
        f"{tree / 'deploy/db/flyway/flyway.conf'}:/flyway/conf/contract.conf:ro",
        base.FLYWAY,
        "-configFiles=/flyway/conf/contract.conf",
        "-connectRetries=10",
        "-connectRetriesInterval=1",
        f"-url=jdbc:postgresql://{database}:5432/runningcity",
        "-user=postgres",
        f"-password={database_password}",
    ]
    if target is not None:
        command.append(f"-target={target}")
    command.append("migrate")
    try:
        base.run(command, cwd=tree)
    except Exception as failure:
        raise ContractStop("FLYWAY_MIGRATION_FAILED") from failure


def seed_role(
    container: str,
    database_password: str,
    nonce: str,
    role: str,
    login_password: str,
) -> tuple[int, str]:
    email = f"finish-abc-{role.lower()}-{nonce}@example.invalid"
    base.REDACTIONS.update({email, login_password})
    safe_password = login_password.replace("'", "''")
    sql = f"""
    WITH owner AS (
      INSERT INTO users(
        email,nickname,password,has_completed_onboarding,is_active
      ) VALUES (
        '{email}','synthetic',crypt('{safe_password}', gen_salt('bf', 4)),true,true
      ) RETURNING user_id
    )
    INSERT INTO user_preferences(
      user_id,has_running_history,fitness_level,target_distance_km,
      resting_heart_rate,has_smart_watch
    ) SELECT user_id,true,'INTERMEDIATE',5,60,true FROM owner RETURNING user_id;
    """
    return int(base.psql(container, database_password, sql)), email


def seed_legacy_terminal(
    container: str,
    database_password: str,
    owner_id: int,
) -> int:
    sql = f"""
    INSERT INTO run_session(
      user_id,type,device_type,start_time,end_time,total_distance,duration,
      avg_pace,avg_heart_rate,elevation
    ) VALUES (
      {owner_id},'NORMAL','PHONE',to_timestamp(946771200),
      to_timestamp(946773000),1111,601,541,121,3
    ) RETURNING session_id;
    """
    return int(base.psql(container, database_password, sql))


def session_count(container: str, database_password: str) -> int:
    return int(base.psql(
        container, database_password, "SELECT count(*) FROM run_session"
    ))


def migration_category(container: str, database_password: str) -> dict[str, object]:
    sql = """
    SELECT jsonb_build_object(
      'version_count', count(*),
      'latest_version', max(version::integer),
      'all_success', bool_and(success),
      'history_sha256', encode(
        digest(string_agg(version || ':' || checksum::text || ':' || success::text,
                          '|' ORDER BY installed_rank), 'sha256'), 'hex'
      )
    )::text
    FROM flyway_schema_history
    WHERE version IS NOT NULL;
    """
    return json.loads(base.psql(container, database_password, sql))


def safe_state(
    container: str,
    database_password: str,
    session_id: int,
) -> dict[str, object]:
    sql = f"""
    WITH session_data AS (
      SELECT s.*,
             i.canonical_sha256 AS input_sha,
             jsonb_build_object(
               'total_distance_m', s.total_distance,
               'duration_s', s.duration,
               'avg_pace_s_per_km', s.avg_pace,
               'avg_heart_rate_bpm', s.avg_heart_rate,
               'elevation_gain_m', s.elevation
             ) AS current_projection,
             CASE WHEN i.input_id IS NULL THEN NULL ELSE jsonb_build_object(
               'total_distance_m', i.canonical_payload->'total_distance_m',
               'duration_s', i.canonical_payload->'duration_s',
               'avg_pace_s_per_km', i.canonical_payload->'avg_pace_s_per_km',
               'avg_heart_rate_bpm', i.canonical_payload->'avg_heart_rate_bpm',
               'elevation_gain_m', i.canonical_payload->'elevation_gain_m'
             ) END AS frozen_projection
      FROM run_session s
      LEFT JOIN ai_generation_input i ON i.session_id=s.session_id
      WHERE s.session_id={session_id}
    )
    SELECT jsonb_build_object(
      'finalized', s.end_time IS NOT NULL,
      'finish_schema_version', s.finish_payload_schema_version,
      'finish_sha256', s.finish_payload_sha256,
      'input_sha256', s.input_sha,
      'job_state', (SELECT state FROM ai_generation_job j
                    WHERE j.session_id=s.session_id),
      'reward_meta_present', s.rewards_meta IS NOT NULL,
      'counts', jsonb_build_object(
        'gps', (SELECT count(*) FROM gps_points g
                WHERE g.session_id=s.session_id),
        'cadence', jsonb_array_length(COALESCE(s.cadence_records,'[]'::jsonb)),
        'heart_rate', jsonb_array_length(COALESCE(s.heart_rate_records,'[]'::jsonb)),
        'route', (SELECT count(*) FROM run_route r
                  WHERE r.session_id=s.session_id),
        'input', (SELECT count(*) FROM ai_generation_input i
                  WHERE i.session_id=s.session_id),
        'job', (SELECT count(*) FROM ai_generation_job j
                WHERE j.session_id=s.session_id),
        'report', (SELECT count(*) FROM run_ai_report r
                   WHERE r.session_id=s.session_id)
      ),
      'current_frozen_projection_match',
        s.frozen_projection IS NOT NULL
        AND s.current_projection = s.frozen_projection,
      'current_projection_sha256', encode(
        digest(s.current_projection::text, 'sha256'), 'hex'
      ),
      'frozen_projection_sha256', CASE WHEN s.frozen_projection IS NULL THEN NULL
        ELSE encode(digest(s.frozen_projection::text, 'sha256'), 'hex') END,
      'owner_totals_sha256', (
        SELECT encode(digest(total_exp::text || ':' || total_credit::text,
                             'sha256'), 'hex')
        FROM users WHERE user_id=s.user_id
      ),
      'state_sha256', encode(digest(concat_ws('|',
        s.user_id::text,COALESCE(s.client_secret_key,'null'),s.type,
        COALESCE(s.base_id::text,'null'),s.device_type,
        s.start_time::text,s.end_time::text,s.total_steps::text,
        s.total_distance::text,s.total_calories::text,s.avg_heart_rate::text,
        s.duration::text,s.avg_cadence::text,s.avg_pace::text,s.elevation::text,
        COALESCE(s.cadence_records::text,'null'),
        COALESCE(s.heart_rate_records::text,'null'),
        COALESCE(s.rewards_meta::text,'null'),
        COALESCE(s.finish_payload_schema_version::text,'null'),
        COALESCE(s.finish_payload_sha256,'null'),
        s.created_at::text,s.updated_at::text,
        COALESCE((SELECT encode(digest(string_agg(
          g.seq::text || ':' || g.created_at::text || ':' ||
          encode(ST_AsEWKB(g.geom),'hex') || ':' || COALESCE(g.speed::text,'null') ||
          ':' || g.row_created_at::text,
          '|' ORDER BY g.seq), 'sha256'),'hex') FROM gps_points g
          WHERE g.session_id=s.session_id),'none'),
        COALESCE((SELECT encode(digest(
          encode(ST_AsEWKB(r.route_geom),'hex') ||
          COALESCE(encode(ST_AsEWKB(r.route_geom_simple),'hex'),'') ||
          COALESCE(r.length_m::text,'') || ':' || r.created_at::text || ':' ||
          r.updated_at::text, 'sha256'),'hex') FROM run_route r
          WHERE r.session_id=s.session_id),'none'),
        COALESCE(s.input_sha,'none'),
        COALESCE((SELECT encode(digest(to_jsonb(j)::text,'sha256'),'hex')
          FROM ai_generation_job j WHERE j.session_id=s.session_id),'none'),
        COALESCE((SELECT encode(digest(string_agg(
          to_jsonb(a)::text,'|' ORDER BY a.attempt_no),'sha256'),'hex')
          FROM ai_generation_attempt a JOIN ai_generation_job j
            ON j.job_id=a.job_id WHERE j.session_id=s.session_id),'none'),
        COALESCE((SELECT encode(digest(
          r.content || ':' || r.model || ':' || r.created_at::text,
          'sha256'),'hex') FROM run_ai_report r
          WHERE r.session_id=s.session_id),'none')
      ), 'sha256'),'hex')
    )::text
    FROM session_data s;
    """
    return json.loads(base.psql(container, database_password, sql))


def provider_aggregate(port: int) -> dict[str, int]:
    status, body = base.request(f"http://127.0.0.1:{port}/state")
    if status != 200 or not isinstance(body, dict):
        raise ContractStop("PROVIDER_STATE_UNAVAILABLE")
    return {
        "started": int(body.get("started", -1)),
        "completed": int(body.get("completed", -1)),
        "active": int(body.get("active", -1)),
        "connection_closed": int(body.get("connection_closed", -1)),
    }


def finish_url(port: int, session_id: int, user_id: int) -> str:
    return (
        f"http://127.0.0.1:{port}/api/v1/sessions/"
        f"{session_id}/finish?userId={user_id}"
    )


def classify(observed: dict[str, object]) -> Classification:
    failures: list[str] = []

    expected_http = {
        "no_token": (401, None),
        "malformed": (401, None),
        "bad_signature": (401, None),
        "expired": (401, None),
        "query_mismatch": (403, "COMMON_4030"),
        "non_owner": (404, "RUN_4040"),
        "owner_create": (201, "COMMON_2000"),
        "first_apply": (200, "COMMON_2000"),
        "semantic_retry": (200, "COMMON_2000"),
        "different_retry": (409, "RUN_4091"),
        "legacy_retry": (409, "RUN_4091"),
    }
    http = observed.get("http", {})
    for name, (status, code) in expected_http.items():
        actual = http.get(name, {})
        if actual.get("status") != status:
            failures.append(f"HTTP_{name.upper()}_STATUS")
        if code is not None and actual.get("code") != code:
            failures.append(f"HTTP_{name.upper()}_CODE")

    rewards = observed.get("reward_rejections", [])
    expected_shapes = {
        "reward_empty_object",
        "reward_zero",
        "reward_positive",
    }
    if {case.get("shape") for case in rewards} != expected_shapes:
        failures.append("REWARD_SHAPE_SET")
    for case in rewards:
        if case.get("status") != 400 or case.get("code") != "RUN_4009":
            failures.append(f"REWARD_{case.get('shape')}_HTTP")
        if case.get("state_unchanged") is not True:
            failures.append(f"REWARD_{case.get('shape')}_MUTATION")
        if case.get("provider_started") != 0:
            failures.append(f"REWARD_{case.get('shape')}_PROVIDER")

    for name in (
        "query_mismatch_db_unchanged",
        "non_owner_state_unchanged",
        "semantic_retry_state_unchanged",
        "different_retry_state_unchanged",
        "legacy_retry_state_unchanged",
        "owner_totals_unchanged",
    ):
        if observed.get(name) is not True:
            failures.append(name.upper())

    main = observed.get("main_state", {})
    counts = main.get("counts", {})
    expected_counts = {
        "gps": 2,
        "cadence": 2,
        "heart_rate": 2,
        "route": 1,
        "input": 1,
        "job": 1,
        "report": 1,
    }
    if counts != expected_counts:
        failures.append("FIRST_APPLIED_COUNTS")
    if main.get("finalized") is not True:
        failures.append("MAIN_NOT_FINALIZED")
    if main.get("finish_schema_version") != 1:
        failures.append("FINISH_SCHEMA_VERSION")
    for key in (
        "finish_sha256",
        "input_sha256",
        "current_projection_sha256",
        "frozen_projection_sha256",
        "state_sha256",
    ):
        value = main.get(key)
        if not isinstance(value, str) or len(value) != 64:
            failures.append(f"MAIN_{key.upper()}")
    if main.get("job_state") != "SUCCEEDED":
        failures.append("JOB_NOT_SUCCEEDED")
    if main.get("reward_meta_present") is not False:
        failures.append("REWARD_META_MUTATED")
    if main.get("current_frozen_projection_match") is not True:
        failures.append("CURRENT_FROZEN_PROJECTION_MISMATCH")
    if main.get("current_projection_sha256") != main.get("frozen_projection_sha256"):
        failures.append("PROJECTION_HASH_MISMATCH")

    provider = observed.get("provider", {})
    if provider != {
        "started": 1,
        "completed": 1,
        "active": 0,
        "connection_closed": 0,
    }:
        failures.append("PROVIDER_COUNTS")

    legacy = observed.get("legacy_state", {})
    if legacy.get("finalized") is not True:
        failures.append("LEGACY_NOT_FINALIZED")
    if legacy.get("finish_schema_version") is not None:
        failures.append("LEGACY_VERSION_BACKFILLED")
    if legacy.get("finish_sha256") is not None:
        failures.append("LEGACY_HASH_BACKFILLED")
    legacy_counts = legacy.get("counts", {})
    if any(legacy_counts.get(name) != 0 for name in (
        "gps", "cadence", "heart_rate", "route", "input", "job", "report"
    )):
        failures.append("LEGACY_SIDE_EFFECTS")

    migration = observed.get("migration", {})
    if migration.get("version_count") != 4:
        failures.append("MIGRATION_VERSION_COUNT")
    if migration.get("latest_version") != 4:
        failures.append("MIGRATION_LATEST_VERSION")
    if migration.get("all_success") is not True:
        failures.append("MIGRATION_NOT_SUCCESSFUL")
    if not isinstance(migration.get("history_sha256"), str):
        failures.append("MIGRATION_HISTORY_HASH")

    return Classification(not failures, tuple(sorted(set(failures))))


def minimal_safe_manifest() -> dict[str, object]:
    return {
        "schema_version": 2,
        "artifact_id": ARTIFACT_ID,
        "run_id": "unit-test",
        "status": "STOP",
        "phase": "PREFLIGHT",
        "reason_category": "NOT_RUN",
        "source": {},
        "environment": {
            "failed_step": Step.NONE.value,
            "last_completed_step": Step.INITIALIZED.value,
        },
        "http": {},
        "db": {},
        "classifications": {},
        "sensitive_data": {
            "tokens_or_claims_recorded": False,
            "passwords_or_secrets_recorded": False,
            "identity_values_recorded": False,
            "client_keys_recorded": False,
            "raw_gps_recorded": False,
            "raw_heart_rate_recorded": False,
            "raw_cadence_recorded": False,
            "request_or_response_bodies_recorded": False,
            "prompt_provider_or_report_body_recorded": False,
            "backend_logs_recorded": False,
            "provider_database_recorded": False,
        },
    }


def evidence_environment(migration: dict[str, object]) -> dict[str, object]:
    return {
        "postgis_image": base.POSTGIS,
        "flyway_image": base.FLYWAY,
        "redis_image": base.REDIS,
        "host_bindings_loopback_only": True,
        "docker_network_internal": False,
        "external_provider_used": False,
        "boot_jar_health": "UP",
        "migration": migration,
    }


def _walk_keys(value: object):
    if isinstance(value, dict):
        for key, nested in value.items():
            yield str(key)
            yield from _walk_keys(nested)
    elif isinstance(value, list):
        for nested in value:
            yield from _walk_keys(nested)


def validate_manifest_privacy(
    manifest: dict[str, object],
    redactions: set[str],
) -> None:
    if set(manifest) != MANIFEST_TOP_LEVEL:
        raise ContractStop("MANIFEST_TOP_LEVEL_SCHEMA")
    environment = manifest.get("environment")
    if not isinstance(environment, dict):
        raise ContractStop("MANIFEST_STEP_SCHEMA")
    step_values = {step.value for step in Step}
    if environment.get("failed_step") not in step_values:
        raise ContractStop("MANIFEST_FAILED_STEP_SCHEMA")
    if environment.get("last_completed_step") not in step_values - {Step.NONE.value}:
        raise ContractStop("MANIFEST_LAST_STEP_SCHEMA")
    forbidden = FORBIDDEN_RAW_KEYS.intersection(_walk_keys(manifest))
    if forbidden:
        raise ContractStop("MANIFEST_FORBIDDEN_KEY")
    encoded = json.dumps(manifest, sort_keys=True).encode()
    for secret in redactions:
        if secret and secret.encode() in encoded:
            raise ContractStop("MANIFEST_SECRET_VALUE")


def seal_raw(
    raw: Path,
    manifest: dict[str, object],
    cleanup: dict[str, object],
    redactions: set[str],
) -> None:
    validate_manifest_privacy(manifest, redactions)
    cleanup_encoded = json.dumps(cleanup, sort_keys=True).encode()
    for secret in redactions:
        if secret and secret.encode() in cleanup_encoded:
            raise ContractStop("CLEANUP_SECRET_VALUE")
    manifest_path = raw / "run-manifest.json"
    cleanup_path = raw / "cleanup-receipt.json"
    manifest_path.write_text(
        json.dumps(manifest, sort_keys=True, indent=2) + "\n",
        encoding="utf-8",
    )
    cleanup_path.write_text(
        json.dumps(cleanup, sort_keys=True, indent=2) + "\n",
        encoding="utf-8",
    )
    for path in (manifest_path, cleanup_path):
        data = path.read_bytes()
        for secret in redactions:
            if secret and secret.encode() in data:
                raise ContractStop("RAW_SECRET_SCAN_FAILED")
    hashes = {
        path.name: sha256_file(path)
        for path in (cleanup_path, manifest_path)
    }
    hash_path = raw / "sha256.json"
    hash_path.write_text(
        json.dumps(hashes, sort_keys=True, indent=2) + "\n",
        encoding="utf-8",
    )
    for path in (manifest_path, cleanup_path, hash_path):
        path.chmod(0o444)
    raw.chmod(0o555)


def emergency_seal(
    raw: Path,
    run_id: str,
    cleanup: dict[str, object],
    redactions: set[str],
    last_completed_step: Step,
) -> None:
    raw.chmod(0o755)
    for name in ("run-manifest.json", "cleanup-receipt.json", "sha256.json"):
        path = raw / name
        if path.exists():
            path.chmod(0o644)
    manifest = minimal_safe_manifest()
    manifest.update({
        "run_id": run_id,
        "status": "STOP",
        "phase": "CLEANUP",
        "reason_category": "EVIDENCE_SEAL_FAILED",
    })
    manifest["environment"] = {
        "failed_step": Step.EVIDENCE_SEAL.value,
        "last_completed_step": last_completed_step.value,
    }
    safe_cleanup = {
        key: value
        for key, value in cleanup.items()
        if isinstance(value, (bool, int, str))
    }
    safe_cleanup.update({
        "status": "STOP",
        "reason_category": "EVIDENCE_SEAL_FAILED",
    })
    seal_raw(raw, manifest, safe_cleanup, redactions)


def safe_stop(process: subprocess.Popen | None) -> bool:
    if process is None:
        return True
    try:
        base.stop_process(process)
        return process.poll() is not None
    except Exception:
        return False


def docker_absent(name: str, kind: str = "container") -> bool:
    command = ["docker", "inspect", name]
    if kind == "network":
        command = ["docker", "network", "inspect", name]
    try:
        return subprocess.run(
            command,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        ).returncode != 0
    except OSError:
        return False


def remove_docker(name: str, kind: str = "container") -> bool:
    command = ["docker", "rm", "-f", name]
    if kind == "network":
        command = ["docker", "network", "rm", name]
    try:
        subprocess.run(
            command,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
    except OSError:
        return False
    return docker_absent(name, kind)


def main() -> int:
    run_id = time.strftime("%Y%m%dT%H%M%SZ", time.gmtime()) + "-" + uuid.uuid4().hex[:8]
    raw = RAW_ROOT / run_id
    raw.mkdir(parents=True, exist_ok=False)

    database_password = secrets.token_urlsafe(24)
    owner_password = secrets.token_urlsafe(18)
    caller_password = secrets.token_urlsafe(18)
    jwt_secret_base64 = base64.b64encode(secrets.token_bytes(32)).decode("ascii")
    base.REDACTIONS.update({
        database_password,
        owner_password,
        caller_password,
        jwt_secret_base64,
        "synthetic-abc-first",
        "synthetic-abc-retry",
        "synthetic-abc-different",
    })
    nonce = uuid.uuid4().hex[:10]
    network = f"rcv2-abc-net-{nonce}"
    database = f"rcv2-abc-db-{nonce}"
    redis = f"rcv2-abc-redis-{nonce}"
    boot_backend = recovery_backend = provider = None
    provider_port = 0
    phase = "PREFLIGHT"
    status = "STOP"
    reason = "UNFINISHED"
    manifest = minimal_safe_manifest()
    manifest.update({"run_id": run_id})
    cleanup: dict[str, object] = {}
    tracker = StepTracker()
    failure_steps = tracker.observation(failed=False)

    try:
        tracker.begin(Step.SOURCE_GUARDS)
        head = base.run(["git", "rev-parse", "HEAD"])
        parent = base.run(["git", "rev-parse", "HEAD^"])
        h3_parent = base.run([
            "git", "rev-parse", f"{EXACT_PREDECESSOR_H3}^"
        ])
        h3_tree = base.run([
            "git", "rev-parse", f"{EXACT_PREDECESSOR_H3}^{{tree}}"
        ])
        h2_parent = base.run([
            "git", "rev-parse", f"{EXACT_PREDECESSOR_H2}^"
        ])
        h2_tree = base.run([
            "git", "rev-parse", f"{EXACT_PREDECESSOR_H2}^{{tree}}"
        ])
        predecessor_parent = base.run([
            "git", "rev-parse", f"{EXACT_PREDECESSOR_H}^"
        ])
        predecessor_tree = base.run([
            "git", "rev-parse", f"{EXACT_PREDECESSOR_H}^{{tree}}"
        ])
        implementation_tree = base.run([
            "git", "rev-parse", f"{EXACT_IMPLEMENTATION_BASE}^{{tree}}"
        ])
        if parent != EXACT_PREDECESSOR_H3:
            raise ContractStop("EXACT_H3_PARENT_MISMATCH")
        if h3_parent != EXACT_PREDECESSOR_H2:
            raise ContractStop("H3_PREDECESSOR_PARENT_MISMATCH")
        if h3_tree != EXACT_PREDECESSOR_H3_TREE:
            raise ContractStop("EXACT_H3_TREE_MISMATCH")
        if h2_parent != EXACT_PREDECESSOR_H:
            raise ContractStop("H2_PREDECESSOR_PARENT_MISMATCH")
        if h2_tree != EXACT_PREDECESSOR_H2_TREE:
            raise ContractStop("EXACT_H2_TREE_MISMATCH")
        if predecessor_parent != EXACT_IMPLEMENTATION_BASE:
            raise ContractStop("PREDECESSOR_IMPLEMENTATION_PARENT_MISMATCH")
        if predecessor_tree != EXACT_PREDECESSOR_TREE:
            raise ContractStop("EXACT_PREDECESSOR_TREE_MISMATCH")
        if implementation_tree != EXACT_IMPLEMENTATION_TREE:
            raise ContractStop("EXACT_IMPLEMENTATION_TREE_MISMATCH")
        changed = set(base.run([
            "git", "diff", "--name-only", EXACT_IMPLEMENTATION_BASE, head
        ]).splitlines())
        if changed != ALLOWED_HARNESS_PATHS:
            raise ContractStop("HARNESS_PATH_ALLOWLIST_MISMATCH")
        successor_changed = set(base.run([
            "git", "diff", "--name-only",
            EXACT_PREDECESSOR_H, EXACT_PREDECESSOR_H2,
        ]).splitlines())
        if successor_changed != ALLOWED_SUCCESSOR_PATHS:
            raise ContractStop("SUCCESSOR_PATH_ALLOWLIST_MISMATCH")
        cumulative_changed = set(base.run([
            "git", "diff", "--name-only", EXACT_PREDECESSOR_H, head
        ]).splitlines())
        if cumulative_changed != ALLOWED_HARNESS_PATHS:
            raise ContractStop("CUMULATIVE_PATH_ALLOWLIST_MISMATCH")
        additive_changed = set(base.run([
            "git", "diff", "--name-only",
            EXACT_PREDECESSOR_H2, EXACT_PREDECESSOR_H3,
        ]).splitlines())
        if additive_changed != ALLOWED_ADDITIVE_PATHS:
            raise ContractStop("ADDITIVE_PATH_ALLOWLIST_MISMATCH")
        h4_changed = set(base.run([
            "git", "diff", "--name-only", EXACT_PREDECESSOR_H3, head
        ]).splitlines())
        if h4_changed != ALLOWED_H4_PATHS:
            raise ContractStop("H4_PATH_ALLOWLIST_MISMATCH")
        if base.run(["git", "status", "--porcelain"]):
            raise ContractStop("DIRTY_WORKTREE")
        if RAW_ROOT.name != ARTIFACT_ID or ARTIFACT_ID in PREDECESSOR_ARTIFACT_IDS:
            raise ContractStop("ARTIFACT_SEPARATION_MISMATCH")
        ignored = subprocess.run(
            ["git", "check-ignore", str(RAW_ROOT / "probe")],
            cwd=ROOT,
            stdout=subprocess.DEVNULL,
        ).returncode == 0
        if not ignored:
            raise ContractStop("RAW_ROOT_NOT_IGNORED")
        tracker.complete()

        tracker.begin(Step.PINNED_IMAGES)
        for image in (base.POSTGIS, base.FLYWAY, base.REDIS):
            try:
                base.run(["docker", "image", "inspect", image])
            except Exception as failure:
                raise ContractStop("PINNED_IMAGE_MISSING") from failure
        tracker.complete()

        with tempfile.TemporaryDirectory(prefix="rcv2-finish-abc-after-") as temp_name:
            tree = Path(temp_name)
            tracker.begin(Step.ARCHIVE_EXTRACTION)
            archived_commit, archive_sha = base.extract_head(tree)
            if archived_commit != head:
                raise ContractStop("ARCHIVE_COMMIT_MISMATCH")
            if archive_sha != archive_inventory_sha256(tree):
                raise ContractStop("ARCHIVE_INVENTORY_MISMATCH")
            tracker.complete()

            tracker.begin(Step.ARCHIVE_BUILD)
            try:
                base.run(
                    ["bash", "Backend/gradlew", "-p", "Backend", "bootJar", "-q"],
                    cwd=tree,
                )
                classpath = base.run(
                    base.contract_classpath_command(tree), cwd=tree
                ).splitlines()[-1]
            except Exception as failure:
                raise ContractStop("ARCHIVE_BUILD_FAILED") from failure
            boot_jar = tree / "Backend" / BOOT_JAR_RELATIVE
            if not boot_jar.is_file():
                raise ContractStop("BOOT_JAR_MISSING")
            tracker.complete()

            tracker.begin(Step.INFRA_START)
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
            tracker.complete()

            tracker.begin(Step.POSTGRES_READY)
            try:
                base.wait(
                    lambda: base.postgres_ready(database, database_password),
                    lambda ready: ready,
                    30,
                    "POSTGRES_STARTUP_TIMEOUT",
                )
            except Exception as failure:
                raise ContractStop("POSTGRES_STARTUP_FAILED") from failure
            tracker.complete()

            tracker.begin(Step.SCHEMA_V3)
            base.run([
                "docker", "exec", "-e", f"PGPASSWORD={database_password}", database,
                "psql", "-U", "postgres", "-d", "runningcity",
                "-v", "ON_ERROR_STOP=1", "-c",
                "CREATE EXTENSION IF NOT EXISTS postgis",
            ])
            flyway_migrate(tree, network, database, database_password, target="3")
            tracker.complete()

            tracker.begin(Step.LEGACY_SEED)
            base.run([
                "docker", "exec", "-e", f"PGPASSWORD={database_password}", database,
                "psql", "-U", "postgres", "-d", "runningcity",
                "-v", "ON_ERROR_STOP=1", "-c",
                "CREATE EXTENSION IF NOT EXISTS pgcrypto",
            ])
            owner_id, owner_email = seed_role(
                database, database_password, nonce, "A", owner_password
            )
            caller_id, caller_email = seed_role(
                database, database_password, nonce, "B", caller_password
            )
            legacy_session_id = seed_legacy_terminal(
                database, database_password, owner_id
            )
            tracker.complete()

            tracker.begin(Step.SCHEMA_V4)
            flyway_migrate(tree, network, database, database_password)
            migration = migration_category(database, database_password)
            tracker.complete()

            tracker.begin(Step.LEGACY_VERIFY)
            legacy_before = safe_state(
                database, database_password, legacy_session_id
            )
            if (
                legacy_before["finish_schema_version"] is not None
                or legacy_before["finish_sha256"] is not None
            ):
                raise ContractStop("LEGACY_ROW_BACKFILLED")
            tracker.complete()

            tracker.begin(Step.LOOPBACK_PORT_DISCOVERY)
            db_port = base.docker_port(database, "5432/tcp")
            redis_port = base.docker_port(redis, "6379/tcp")
            tracker.complete()

            tracker.begin(Step.BOOT_JAR_HEALTH)
            boot_port = base.free_port()
            boot_backend = start_boot_jar(
                tree,
                boot_port,
                db_port,
                redis_port,
                database_password,
                jwt_secret_base64,
                tree / "bootjar.log",
            )
            if not safe_stop(boot_backend):
                raise ContractStop("BOOT_JAR_STOP_FAILED")
            boot_backend = None
            tracker.complete()

            tracker.begin(Step.PROVIDER_START)
            provider = subprocess.Popen(
                [
                    sys.executable,
                    str(tree / "tools/v2_ai_recovery_fake_provider.py"),
                    "--state",
                    str(tree / "provider-state.sqlite"),
                    "--port",
                    "0",
                ],
                stdout=subprocess.PIPE,
                stderr=subprocess.DEVNULL,
                text=True,
            )
            if provider.stdout is None:
                raise ContractStop("PROVIDER_STDOUT_MISSING")
            provider_port = int(provider.stdout.readline().strip())
            base.request(
                f"http://127.0.0.1:{provider_port}/configure",
                "POST",
                {"outcomes": ["success"]},
            )
            tracker.complete()

            tracker.begin(Step.RECOVERY_BACKEND_START)
            recovery_port = base.free_port()
            recovery_backend, _ = base.start_backend(
                tree,
                classpath,
                recovery_port,
                provider_port,
                db_port,
                redis_port,
                database_password,
                "process-2-success",
                tree / "recovery.log",
                {
                    "JWT_ISSUER": JWT_ISSUER,
                    "JWT_SECRET_BASE64": jwt_secret_base64,
                    "JWT_ACCESS_TOKEN_TTL": "2s",
                    "SERVER_ADDRESS": "127.0.0.1",
                },
            )
            tracker.complete()

            phase = "EXECUTION"
            tracker.begin(Step.AUTH_MATRIX)
            expired_token, login_category = login(
                recovery_port, owner_email, owner_password
            )
            create_url_a = (
                f"http://127.0.0.1:{recovery_port}/api/v1/sessions?userId={owner_id}"
            )
            no_token = http_request(create_url_a, "POST", CREATE)
            malformed = http_request(create_url_a, "POST", CREATE, "malformed")
            signature_token, _ = login(recovery_port, owner_email, owner_password)
            signature = http_request(
                create_url_a, "POST", CREATE, bad_signature(signature_token)
            )
            time.sleep(2.2)
            expired = http_request(create_url_a, "POST", CREATE, expired_token)

            before_query_count = session_count(database, database_password)
            token_a, _ = login(recovery_port, owner_email, owner_password)
            query_mismatch = http_request(
                f"http://127.0.0.1:{recovery_port}/api/v1/sessions?userId={caller_id}",
                "POST",
                CREATE,
                token_a,
            )
            query_mismatch_unchanged = (
                session_count(database, database_password) == before_query_count
            )

            token_a, _ = login(recovery_port, owner_email, owner_password)
            owner_create = http_request(create_url_a, "POST", CREATE, token_a)
            if owner_create[0] != 201 or not isinstance(owner_create[1], dict):
                raise ContractFail("OWNER_CREATE_FAILED")
            session_id = int(owner_create[1]["data"]["sessionId"])
            before_finish = safe_state(database, database_password, session_id)

            token_b, _ = login(recovery_port, caller_email, caller_password)
            non_owner = http_request(
                finish_url(recovery_port, session_id, caller_id),
                "POST",
                ACCEPTED_FINISH,
                token_b,
            )
            after_non_owner = safe_state(database, database_password, session_id)
            tracker.complete()

            tracker.begin(Step.REWARD_MATRIX)
            reward_results = []
            for shape, payload in rejected_reward_payloads():
                before_reward = safe_state(database, database_password, session_id)
                token_a, _ = login(recovery_port, owner_email, owner_password)
                reward_status, reward_body = http_request(
                    finish_url(recovery_port, session_id, owner_id),
                    "POST",
                    payload,
                    token_a,
                )
                after_reward = safe_state(database, database_password, session_id)
                reward_results.append({
                    "shape": shape,
                    "status": reward_status,
                    "code": reward_body.get("code")
                    if isinstance(reward_body, dict) else None,
                    "state_unchanged": before_reward == after_reward,
                    "provider_started": provider_aggregate(provider_port)["started"],
                })
            tracker.complete()

            tracker.begin(Step.FIRST_APPLY)
            owner_totals_before = before_finish["owner_totals_sha256"]
            token_a, _ = login(recovery_port, owner_email, owner_password)
            first_apply = http_request(
                finish_url(recovery_port, session_id, owner_id),
                "POST",
                ACCEPTED_FINISH,
                token_a,
            )
            if first_apply[0] != 200:
                raise ContractFail("FIRST_APPLY_FAILED")
            first_state = base.wait(
                lambda: safe_state(database, database_password, session_id),
                lambda value: value["job_state"] == "SUCCEEDED"
                and value["counts"]["report"] == 1,
                15,
                "FIRST_REPORT_TIMEOUT",
            )
            tracker.complete()

            tracker.begin(Step.RETRY_MATRIX)
            token_a, _ = login(recovery_port, owner_email, owner_password)
            semantic_retry = http_request(
                finish_url(recovery_port, session_id, owner_id),
                "POST",
                semantic_retry_payload(),
                token_a,
            )
            semantic_state = safe_state(database, database_password, session_id)

            token_a, _ = login(recovery_port, owner_email, owner_password)
            different_retry = http_request(
                finish_url(recovery_port, session_id, owner_id),
                "POST",
                different_retry_payload(),
                token_a,
            )
            different_state = safe_state(database, database_password, session_id)

            token_a, _ = login(recovery_port, owner_email, owner_password)
            legacy_retry = http_request(
                finish_url(recovery_port, legacy_session_id, owner_id),
                "POST",
                semantic_retry_payload(),
                token_a,
            )
            legacy_after = safe_state(
                database, database_password, legacy_session_id
            )
            provider_state = provider_aggregate(provider_port)
            tracker.complete()

            tracker.begin(Step.CLASSIFICATION)
            http_categories = {
                "no_token": response_category(*no_token),
                "malformed": response_category(*malformed),
                "bad_signature": response_category(*signature),
                "expired": response_category(*expired),
                "query_mismatch": response_category(*query_mismatch),
                "non_owner": response_category(*non_owner),
                "owner_create": response_category(*owner_create),
                "first_apply": response_category(*first_apply),
                "semantic_retry": response_category(*semantic_retry),
                "different_retry": response_category(*different_retry),
                "legacy_retry": response_category(*legacy_retry),
            }
            observed = {
                "http": http_categories,
                "reward_rejections": reward_results,
                "query_mismatch_db_unchanged": query_mismatch_unchanged,
                "non_owner_state_unchanged": before_finish == after_non_owner,
                "semantic_retry_state_unchanged": first_state == semantic_state,
                "different_retry_state_unchanged": first_state == different_state,
                "legacy_retry_state_unchanged": legacy_before == legacy_after,
                "owner_totals_unchanged": (
                    first_state["owner_totals_sha256"] == owner_totals_before
                ),
                "main_state": first_state,
                "legacy_state": legacy_after,
                "provider": provider_state,
                "migration": migration,
            }
            result = classify(observed)

            manifest.update({
                "source": {
                    "harness_commit": head,
                    "h3_commit": EXACT_PREDECESSOR_H3,
                    "h3_tree": EXACT_PREDECESSOR_H3_TREE,
                    "h2_commit": EXACT_PREDECESSOR_H2,
                    "h2_tree": EXACT_PREDECESSOR_H2_TREE,
                    "predecessor_commit": EXACT_PREDECESSOR_H,
                    "predecessor_tree": EXACT_PREDECESSOR_TREE,
                    "implementation_base": EXACT_IMPLEMENTATION_BASE,
                    "implementation_tree": EXACT_IMPLEMENTATION_TREE,
                    "archive_inventory_sha256": archive_sha,
                    "boot_jar_sha256": sha256_file(boot_jar),
                    "harness_sha256": sha256_file(
                        tree / "tools/finish_abc_after.py"
                    ),
                    "test_sha256": sha256_file(
                        tree / "tests/test_finish_abc_after.py"
                    ),
                },
                "environment": evidence_environment(migration),
                "http": {
                    "login_contract": login_category,
                    "matrix": http_categories,
                    "reward_rejections": reward_results,
                },
                "db": {
                    "main": first_state,
                    "legacy": legacy_after,
                    "provider": provider_state,
                    "query_mismatch_db_unchanged": query_mismatch_unchanged,
                    "non_owner_state_unchanged": before_finish == after_non_owner,
                    "semantic_retry_state_unchanged": first_state == semantic_state,
                    "different_retry_state_unchanged": first_state == different_state,
                    "legacy_retry_state_unchanged": legacy_before == legacy_after,
                    "owner_totals_unchanged": (
                        first_state["owner_totals_sha256"] == owner_totals_before
                    ),
                },
                "classifications": {
                    "passed": result.passed,
                    "failure_categories": list(result.failures),
                },
            })
            if result.passed:
                status, reason = "PASS", "NONE"
            else:
                status, reason = "FAIL", "INVARIANT_MISMATCH"
            tracker.complete()
    except Exception as failure:
        status, reason = exception_outcome(failure)
        failure_steps = tracker.observation(failed=True)
    finally:
        outcome_phase = phase
        prior_failure_steps = failure_steps
        tracker.begin(Step.CLEANUP)
        recovery_stopped = safe_stop(recovery_backend)
        boot_stopped = safe_stop(boot_backend)
        provider_stopped = safe_stop(provider)
        database_removed = remove_docker(database)
        redis_removed = remove_docker(redis)
        network_removed = remove_docker(network, "network")
        cleanup = {
            "recovery_backend_stopped": recovery_stopped,
            "boot_backend_stopped": boot_stopped,
            "provider_stopped": provider_stopped,
            "database_removed": database_removed,
            "redis_removed": redis_removed,
            "network_removed": network_removed,
            "provider_database_recorded": False,
            "logs_recorded": False,
        }
        cleanup_complete = all(
            value for key, value in cleanup.items()
            if key not in {"provider_database_recorded", "logs_recorded"}
        )
        if not cleanup_complete:
            status, reason = "STOP", "CLEANUP_INCOMPLETE"
            outcome_phase = "CLEANUP"
            failure_steps = tracker.observation(failed=True)
        else:
            tracker.complete()
            if prior_failure_steps["failed_step"] == Step.NONE.value:
                failure_steps = tracker.observation(failed=False)
        cleanup.update({"status": status, "reason_category": reason})
        manifest.update({
            "status": status,
            "phase": outcome_phase,
            "reason_category": reason,
        })
        environment = manifest.setdefault("environment", {})
        if not isinstance(environment, dict):
            environment = {}
            manifest["environment"] = environment
        environment.update(failure_steps)
        try:
            tracker.begin(Step.EVIDENCE_SEAL)
            seal_raw(raw, manifest, cleanup, set(base.REDACTIONS))
            tracker.complete()
        except Exception:
            status, reason = "STOP", "EVIDENCE_SEAL_FAILED"
            try:
                emergency_seal(
                    raw,
                    run_id,
                    cleanup,
                    set(base.REDACTIONS),
                    tracker.last_completed,
                )
            except Exception:
                pass

    print(json.dumps({
        "status": status,
        "reason_category": reason,
        "raw": str(raw.relative_to(ROOT)),
    }, sort_keys=True))
    return 0 if status == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
