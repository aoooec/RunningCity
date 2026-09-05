# RCV2-32D controlled coaching activation evidence

## Outcome

RCV2-32D connects the accepted coaching-generation primitive to newly created,
allowlisted `NORMAL + PHONE` sessions without allowing the legacy and coaching
paths to run for the same session. Admission and provider execution remain
independent and default OFF.

No production provider transport, credential, deployment, proposal/mission
flow, client UI, profile-goal synchronization, resume, portfolio, cover letter,
or PDF was added or changed.

## Immutable admission and exclusive generation

- `runningcity.coaching.admission.enabled` defaults to `false`.
- When enabled, `runningcity.coaching.admission.allowlisted-user-ids` is checked
  against the authenticated principal only during session creation.
- Only new `NORMAL + PHONE` create-then-finish sessions can store
  `COACHING_V1`, `RCV2-COACHING-ADMISSION-001`, and database selection time in
  the original insert.
- Existing and unselected rows retain null selection fields, which means
  `LEGACY`. V13 performs no backfill.
- A database trigger rejects any later selection-field update.

For a selected session, finish-time legacy async generation and
`RUN_REPORT_COMPAT` creation return without invoking or queuing the legacy
provider path. The Bearer-protected V1 manual generation route repeats the
owner predicate: a missing/non-owned finalized session is `COMMON_4040`, while
the selected owner receives `COACHING_4090`. A legacy owner retains the prior
manual behavior.

## Atomic coaching job and runtime boundary

The direct readiness adapter and reconciliation path now enter the same
transaction. That transaction locks the current source set, freezes or verifies
one immutable `RUN_COACHING_V1` input, checks the immutable session lane, and
inserts or reuses one `RUN_COACHING_V1` job. If an input exists but its selected
session has no job, reconciliation can recover the missing job without creating
a new input. Unselected sources may retain the previously accepted frozen-input
behavior but never create a coaching job.

`runningcity.coaching.worker.enabled` defaults to `false`. When enabled, startup
requires valid bounded retry/runtime settings and exactly one externally
provided `ProviderTransport`; this slice intentionally provides no live
transport. The coaching worker and its retry/lease recovery select only
`RUN_COACHING_V1` jobs joined to a selected session. The recovery-contract
worker and scheduler select only null-lane `RUN_REPORT_COMPAT` work. The two
directions cannot claim, release, or recover each other's jobs.

Normal rollback disables admission and lets already selected work drain while
the coaching worker remains enabled. Emergency rollback additionally disables
the coaching worker, leaving its durable jobs unchanged. Neither rollback
rewrites a lane or falls back to legacy generation.

The accepted RCV2-23 public status/retry contract remains owner-scoped and now
also requires the selected lane in its database predicate. Before a coaching
job exists, the public resource remains 404.

## Git evidence

- Exact accepted base: `eace2a90fe1292abab6e2e5ecf35e726c9cce708`
- Activation manifest: `2a5484c`
- Immutable session admission: `2e95557`
- Exclusive legacy/manual/claim guards: `50850fe`
- Selected job and scoped worker connection: `de0d6c2`
- Nullable admission SQL correction: `e951d46`
- Authenticated manual end-to-end harness: `61ec03c`

## Validation evidence

Observed results on the committed implementation lineage:

- `bash Backend/gradlew -p Backend clean build --rerun-tasks`: 243 total;
  163 executed and passed, 80 database-dependent skipped, zero failures/errors.
- `python3 tools/ai_recovery_db_contract.py`: PASS on a fresh
  PostgreSQL/PostGIS/Flyway stack; 84 executed, zero skipped/failures/errors.
- `python3 tools/v2_ai_recovery_contract.py`: PASS, including restart recovery,
  lease expiry, retry/final failure behavior, stored manual response, and exact
  process cleanup.

The database suite directly proves V13 no-backfill adoption, lane shape and
immutability, real repository creation for both null and selected lanes,
owner/non-owner manual boundaries, no compat job for a selected session,
direct/reconciler concurrent convergence, no coaching job for an unselected
source, coaching-only claim, and bidirectional retry/lease scope isolation.

Two preliminary end-to-end runs stopped safely before acceptance. The first
exposed PostgreSQL type inference for the nullable lane reused in a `CASE`; the
repository now casts that parameter and the DB suite invokes the real method.
The second exposed that the older harness did not send Bearer authentication to
the newly protected manual route; it now reuses only the per-run synthetic owner
token already used for create/finish. No production credential was used or
retained.

## Deliberate exclusions and claim boundary

This is a controlled, default-OFF production backend connection with fake/local
contract validation. It is not evidence of a live provider call, deployed
canary, user-facing coaching completion, AI quality, latency, cost, or production
throughput.
