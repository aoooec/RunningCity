# Correction C: finish terminal idempotency evidence

## Scope and provenance

- Branch: `codex/runningcity-finish-terminal-idempotency`
- Clean predecessor: `d09793081d4ee8dde6475ffa81841f2749374e24`
- Scope: phone finish terminal fingerprinting, retry outcomes, side-effect gating,
  canonicalization, migration compatibility, and regression evidence.
- Excluded: correction/history payload storage, legacy row repair, reward policy changes,
  durable legacy AI outbox, watch authentication, publication, push, PR, and deploy.

## Implemented contract

- Flyway V4 adds nullable `finish_payload_schema_version` and
  `finish_payload_sha256` columns with pair, V1-only, lowercase SHA-256, and terminal
  checks. No legacy backfill is present.
- FinishPayloadV1 hashes fixed-order UTF-8 JSON containing start/end, all summary
  fields, GPS, cadence, and heart-rate records.
- Identity/session, `clientSecretKey`, rewards, and session type/base/device are
  excluded.
- Optional cadence/heart-rate null equals empty; altitude null equals zero; speed null
  remains distinct from zero; decimals use plain normalized representation.
- Cadence/heart-rate records are sorted by sequence and duplicate sequences fail with
  `RUN_4010`. GPS keeps the existing ordered-contiguous validation.
- One owner/session `FOR UPDATE` operation returns `NOT_FOUND`, `FIRST_APPLIED`,
  `IDEMPOTENT_RETRY`, or `CONFLICT`.
- Only `FIRST_APPLIED` writes GPS/route data, creates the recovery job, or invokes the
  controller AI router. Identical retries return the existing `COMMON_2000` response.
  Different and legacy-unverifiable retries return `SESSION_FINALIZED / RUN_4091`.

## Verification performed

### PostgreSQL and Flyway

Command:

```text
python3 tools/ai_recovery_db_contract.py
```

Observed result: `AI recovery DB contract: PASS`.

The contract creates an isolated PostGIS database, migrates only through V3, inserts
one legacy finalized and one unfinished run, then adopts V4. It verifies both existing
rows retain null fingerprints before running the DB-backed tests.

DB-backed assertions passed for:

- valid and invalid V4 constraint shapes;
- identical sequential retry: one apply, both success, unchanged snapshot;
- different sequential retry: `RUN_4091`, unchanged terminal snapshot;
- legacy finalized retry: `RUN_4091`, no mutation or completion call;
- identical concurrent retry: exactly one `FIRST_APPLIED`, one
  `IDEMPOTENT_RETRY`, one GPS write, and one completion side effect;
- different concurrent retry: exactly one winner and one conflict, with final summary
  equal to the winner;
- rejected re-finish cannot change current summary or the single frozen AI input/job.

### Backend and Python

```text
bash gradlew test
env PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s tests
```

Observed results:

- Backend: `BUILD SUCCESSFUL`
- Python: `Ran 30 tests ... OK`

The Backend suite includes the V1 golden canonical JSON/SHA-256 fixture, normalization
equivalence, speed null distinction, duplicate sequence rejection, service side-effect
isolation, HTTP `COMMON_2000`/`RUN_4091` behavior, owner checks, and Correction B reward
fail-closed regression coverage.

### React

```text
npm ci
npm run build
npm run lint
```

Observed results:

- Build: PASS (`vite ... built`)
- Lint: unavailable because `Frontend/eslint.config.js` imports
  `eslint-plugin-jsx-a11y`, while neither `package.json` nor `package-lock.json` declares
  that package. ESLint stops with `ERR_MODULE_NOT_FOUND` before linting source.

No React source change was required for C. The only in-repository occurrence of
`completeEntrySession` is its definition, the shared fetch layer already exposes a 409
body via `error.response`, and identical retries retain the existing success shape. A
consumer-specific conflict message would require a real caller/UX boundary and is not
invented here.

`npm ci` reported 14 dependency audit findings (1 low, 1 moderate, 12 high); no automatic
audit fix or dependency mutation was authorized or performed.

## Residual boundary

- Legacy async AI dispatch remains non-durable and is intentionally not retriggered by
  an idempotent retry. Durable outbox/recovery-only cutover remains separate work.
- Historical terminal rows are not repaired and always fail closed on re-finish.
- The corrected integrated after one-shot has not been run. It remains reserved for the
  separately approved single execution after A+B+C implementation/DB validation PASS.
