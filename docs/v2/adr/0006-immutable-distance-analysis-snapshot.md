# ADR 0006: Immutable distance analysis snapshot

- Status: Accepted
- Date: 2026-09-03
- Issue: RCV2-12
- Snapshot contract: `RCV2-DISTANCE-SNAPSHOT-001`
- Distance fact dependency: `RCV2-DISTANCE-FACT-FIXTURE-001`

## Problem

RCV2-11 made `run_route.length_m` the authoritative first-slice distance
observation and defined a deterministic conversion to a bounded distance fact.
That isolated fact is not yet durable analysis input. A later report or mission
must be able to refer to the exact terminal run revision and distance outcome it
used without reading a mutable one-row-per-session analysis record.

The first slice also needs a narrow eligibility decision. The stored run model
has `type` and `device_type`, but no independent `ingestion_route` column. It
would therefore be incorrect to persist `CREATE_THEN_FINISH` as though the
database had observed that fact directly.

## Decision

### Eligibility and source projection

An automatic first-slice snapshot is eligible only when the persisted source
row satisfies every predicate below:

- `type = 'NORMAL'`;
- `device_type = 'PHONE'`;
- `end_time IS NOT NULL`;
- `finish_payload_schema_version = 1`;
- `finish_payload_sha256 IS NOT NULL`.

The finish schema and digest are written by the current authenticated phone
finish path on its first successful terminal transition. Together with the
stored run type and device they are a durable proxy for the currently supported
`NORMAL + PHONE + CREATE_THEN_FINISH` contract. They are not a separately
observed ingestion-route fact. If another ingestion path later writes the same
terminal fingerprint fields, the snapshot contract must be revised before that
path becomes eligible.

Legacy finalized rows without a terminal fingerprint, Entry runs, watch-device
runs, and unfinished rows fail closed. The internal source query reads
`run_session` and `run_route` in one projection with a left join. It copies the
server-stored owner, type, device, finish version and finish digest and reads the
nullable `run_route.length_m`. It never reads or falls back to the client
summary's `run_session.total_distance`.

### Immutable result

Every eligible distance fact outcome is materialized: `AVAILABLE`, `MISSING`,
and `INVALID`. Missing or invalid distance is not a failed run and is not by
itself a failed coaching operation. Persisting the bounded outcome distinguishes
an attempted analysis with an absent or corrupt route value from analysis that
never ran.

The table stores:

- an opaque identity;
- the source session and server-copied owner;
- the actual stored source run type and device type;
- the terminal finish schema and SHA-256 digest;
- the single snapshot contract version;
- the RCV2-11 source, unit, status, reason and optional canonical metres;
- database-server calculation time.

The initial `snapshot_contract_version` is
`RCV2-DISTANCE-SNAPSHOT-001`. It binds the eligibility selector and the
RCV2-11 canonicalization and result semantics together. The schema does not
invent separate analysis, calculator, quality-policy, or distance-contract
version axes. There is no first-slice GPS anomaly or discrepancy quality policy.

The semantic identity is:

```
(source_session_id,
 source_finish_schema_version,
 source_finish_sha256,
 snapshot_contract_version)
```

The remaining immutable payload is deliberately not part of that key. A
conflict with the same identity must have an identical owner, source selectors,
and result. A mismatch is a determinism invariant failure and must never update
the existing row.

Rows have no `updated_at`. Database constraints enforce the RCV2-11
status/reason/value combinations, and a database guard rejects retained-row
updates. Deleting a source session may cascade-delete its snapshots according
to the existing data-retention lifecycle, so immutability is claimed only while
a row is retained, not as permanent retention.

### Creation and concurrency

The materializer:

1. reads one eligible source projection;
2. canonicalizes the nullable route length with RCV2-11;
3. inserts with `ON CONFLICT DO NOTHING RETURNING analysis_snapshot_id`;
4. when another creator won, reads the existing identity and compares the full
   immutable payload;
5. reuses the same identity when equal or raises a bounded invariant failure
   when different.

The unique constraint is the persisted first-winner arbiter. Multiple callers
may read and calculate concurrently. This contract claims at most one persisted
snapshot per semantic identity and idempotent identity reuse; it does not claim
exactly-once calculation or handler execution. `ON CONFLICT DO UPDATE` is
forbidden because it would violate snapshot immutability.

### Transaction boundary

The phone finish transaction remains the owner of terminal session, GPS, route,
and existing completion-job persistence. Only the phone finish endpoint's
`FIRST_APPLIED` branch invokes the snapshot port. The materializer runs after
that transaction commits and uses its own transaction, so it observes the
committed route and cannot roll back or alter the successful finish response.
An Entry session finalized through that endpoint reaches the port but fails
closed in the eligibility projection and persists no snapshot. Watch upload
does not invoke the port. Identical and conflicting finish retries do not reach
the `FIRST_APPLIED` branch and therefore do not invoke it.

The after-commit adapter catches snapshot failures at a bounded error-code
boundary and must not log GPS, route values, payload digests, exception bodies,
or other raw running data.

## Alternatives rejected

### Persist only available distance

Rejected because snapshot absence would not distinguish a missing or invalid
source from a materializer that never ran. A second outcome store would recreate
the same state model elsewhere.

### Persist no unusable outcome

Rejected because it loses auditability and makes repeated processing of the
same terminal revision indistinguishable from first processing.

### Mutable row keyed only by session

Rejected because a contract or source-revision change would overwrite the
evidence already referenced by downstream work.

### Lock the terminal session or update on conflict

Rejected because the source is already committed and terminal. A new session
lock adds coupling without replacing the unique constraint, while update-on-
conflict destroys immutability.

## Activation, failure, and deferred work

Automatic creation applies only to eligible `FIRST_APPLIED` completions after
this feature is activated. Reads never lazily create a snapshot and this change
does not scan or backfill history.

An in-memory after-commit invocation can be lost if the process stops after the
finish commits and before materialization completes. RCV2-13 owns a durable work
reference, retry/restart recovery, explicit repair or backfill, failure
injection, and a new source revision for any approved correction. RCV2-12 does
not claim automatic creation under process loss or exactly-once execution.

This decision does not add an external provider, API response, client distance
fallback or discrepancy threshold, GPS jump or impossible-speed detection,
duration, pace, cadence, heart-rate analysis, reflection, prompt, report,
mission, or evaluation behavior.
