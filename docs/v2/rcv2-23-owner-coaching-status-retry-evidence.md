# RCV2-23 owner coaching status and retry evidence

## Outcome

RCV2-23 adds an authenticated, session-scoped public status read and a guarded
manual retry for the accepted RCV2-32B/C coaching job. It reuses only the
existing frozen `RUN_COACHING_V1` input and existing job.

External routes, including the configured `/api/v1` context path, are:

- `GET /api/v1/v2/sessions/{sessionId}/coaching`
- `POST /api/v1/v2/sessions/{sessionId}/coaching/retry`

Both require the Bearer principal. The server repeats the session owner
predicate in the database query. A missing resource and a non-owner request use
the same `COMMON_4040` response so resource existence is not disclosed.

## Public response contract

The successful `data` object contains exactly:

```json
{
  "status": "FAILED_RETRYABLE",
  "retryAllowed": false,
  "retryAvailableAt": "2026-09-05T12:00:00Z"
}
```

No job/input/attempt identifier, attempt count, limit, lease, internal error,
provider detail, or audit field is exposed. `retryAvailableAt` is non-null only
for `FAILED_RETRYABLE` with a remaining attempt; otherwise it is null.

## Atomic retry boundary

The POST performs one conditional update of the existing coaching job. It can
change only `FAILED_RETRYABLE` to `PENDING` when:

- `attempt_count < max_attempts`;
- `next_attempt_at` is non-null and no later than the database clock;
- job, immutable input, session, and authenticated owner identities all match.

The update clears only `next_attempt_at` and advances `updated_at`. It does not
insert or replace an input/job, reset `attempt_count`, alter attempt audit rows,
or call a provider. `PENDING`, `PROCESSING`, `SUCCEEDED`, and `FAILED_FINAL`
remain unchanged. Concurrent or repeated callers receive the current public
state; the database changes at most one row across the competing calls.

## Git evidence

- Exact base: `4dda00595f163c40d2824bac4eba608d08e100e8`
- Feature: `19bf8472fbfe12bf36170efd084c619d5a50cdd3`
- Contract tests: `d1189f38a46765d5ffa7c1f9f1e179cc278a7441`
- Recovery harness JWT correction: `70aa7c76473efd188d4a86f4482c251bb52c1af9`

The harness correction creates a per-run synthetic key and token and sends the
Bearer header only to the already protected session create/finish calls. It
does not use or retain a production credential.

## Validation evidence

Observed commands and results:

- `bash Backend/gradlew -p Backend clean test --rerun-tasks`: 227 total, 152
  executed and passed, 75 database-dependent skipped, zero failures/errors.
- `python3 tools/ai_recovery_db_contract.py`: PASS on a fresh PostgreSQL/Flyway
  stack; 79 executed, zero skipped/failures/errors.
- `python3 tools/v2_ai_recovery_contract.py`: PASS on the committed tree. The
  ignored local receipt is under
  `.evidence/raw/RCV2-AI-RECOVERY-001/20260905T064440Z-25defd07/`.

The database suite directly proves owner/non-owner behavior, future and
exhausted retry gates, unchanged non-retryable states, and two concurrent retry
transactions with an update-count sum of one. It also proves that job/input
identity, attempt rows, and `attempt_count` remain unchanged.

Two preliminary end-to-end runs stopped before feature execution because the
older harness first lacked JWT configuration and then sent no Bearer header.
The separate harness commit corrected those validation prerequisites; the next
clean committed-tree run passed.

## Deliberate exclusions

No new coaching job/input creation, provider invocation, selector cutover,
production provider/key, mission/proposal activation, client UI change,
deployment, resume, or portfolio change is included.
