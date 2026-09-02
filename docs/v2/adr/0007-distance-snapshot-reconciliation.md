# ADR 0007: Bounded database reconciliation for distance snapshots

- Status: Accepted
- Date: 2026-09-03
- Issue: RCV2-13
- Snapshot contract: `RCV2-DISTANCE-SNAPSHOT-001`
- Depends on: ADR 0006 and `RCV2-DISTANCE-FACT-FIXTURE-001`

## Problem

RCV2-12 materializes an immutable distance snapshot after a successful phone
finish commits. The finish response is isolated from snapshot failures, which
preserves the core run, but an in-memory call can be lost if the JVM stops
between the commit and materialization. A recovery mechanism is required
without creating a second durable job system for a short deterministic database
operation.

The system must also exclude historical terminal sessions. Flyway history is a
deployment ledger, not an application activation boundary, and inferring a
business cutoff from migration metadata would couple runtime semantics to an
operator detail.

## Confirmed source premise

The current schema gives every `run_session` a database-maintained
`updated_at`. V1 installs a `BEFORE UPDATE` trigger that replaces it with
database `now()`. The authenticated phone finish performs the terminal update,
so an accepted finish records its database transaction time there.

Correction C makes the eligible terminal source stable in current production
code:

- the first owner-scoped phone finish writes `end_time` and the terminal finish
  schema and digest;
- an identical retry is a no-op;
- a different or legacy retry is rejected;
- GPS, route and downstream work run only for `FIRST_APPLIED`;
- the watch upsert can still update a session, but its persisted device is
  `WATCH` and therefore fails the RCV2-12 eligibility selector;
- current JPA uses of `RunSession` are reads, and the mapped timestamps are not
  application-updatable.

If a future eligible writer mutates terminal phone sessions, `updated_at` can no
longer be treated as the activation comparison time and this contract must be
revised before that writer is enabled.

## Decision

### Explicit activation

V6 creates one schema-owned immutable activation row keyed by
`RCV2-DISTANCE-SNAPSHOT-001`. Its `activated_at` is assigned by the database
when the migration is applied. Runtime code reads this row directly and does
not inspect Flyway history.

Automatic reconciliation considers only a source whose terminal
`run_session.updated_at` is at or after that activation time. Earlier sessions
remain historical even if they otherwise match the eligibility selector. No
read path creates a snapshot and no automatic history scan or backfill is
introduced.

The activation row rejects update and delete. A later contract receives its own
approved activation record rather than rewriting this cutoff.

### Durable recovery reference

No snapshot job, outbox, queue, lease, attempt ledger, broker, or generic work
framework is added. `ai_generation_job` is not reused.

The durable recovery reference already exists as:

- the terminal source identity `(session_id, finish schema, finish digest)`;
- the current snapshot contract version;
- the absence of the matching immutable snapshot.

An eligible source remains discoverable until the matching snapshot commits.
A failed transaction or stopped process adds no intermediate state that can
hide it.

### One-candidate transaction

One `reconcileOne` invocation handles at most one source. It opens a short
database transaction and selects the oldest current-contract candidate with
`FOR UPDATE OF run_session SKIP LOCKED`. The query applies the RCV2-12
eligibility selector, joins the explicit activation, excludes an existing
semantic snapshot identity, and left-joins the route so a missing route remains
a materializable `MISSING` fact.

The claimed source is canonicalized and inserted in that same transaction.
The RCV2-12 unique identity and full-payload conflict comparison remain the
persisted first-winner arbiter. The materializer uses propagation `REQUIRED`:

- a standalone post-commit call has no transaction and therefore starts one;
- a reconciler call joins the candidate-lock transaction.

Commit releases the source lock and makes the snapshot visible together.
Rollback releases the lock without a snapshot, so a later invocation can find
the source again. Concurrent reconcilers skip a locked source instead of
waiting or double-owning it. Multiple calculations may still occur across
rollbacks or races; this design claims convergence to at most one persisted
identity, not exactly-once execution.

### Runtime polling and failure boundary

The existing best-effort phone-finish materialization remains unchanged. A
small scheduled adapter invokes `reconcileOne` using a configurable fixed delay
and handles at most one candidate per tick. The default is an operational
setting, not a retry SLO, latency promise, or product threshold.

A transient database or invariant failure rolls back the reconciliation
transaction. The scheduler logs only a fixed event and bounded error code. It
does not log a session or user identifier, finish digest, route value,
coordinate, request or exception body, or full throwable. With no attempt
ledger this slice does not expose attempt counts or promise a retry deadline.

## Alternatives rejected

### Snapshot job or outbox

Rejected for this bounded database-only derivation. The terminal source and
snapshot absence already provide durable work discovery, while another job
state machine would duplicate leasing, retry and lifecycle infrastructure.

### Reuse the AI generation job

Rejected because snapshot recovery is a prerequisite database derivation with
a different identity and failure boundary. Coupling it to provider-oriented job
state would obscure both contracts.

### Infer activation from Flyway history

Rejected because schema application history is not the application-owned
eligibility cutoff and can differ across adoption and operational workflows.

### Claim and materialize in separate transactions

Rejected because no durable claim state is permitted. Releasing the source lock
before insert would add a race without improving recovery. The operation is
bounded to one source and contains no provider or network call, so one short
transaction is the simpler safe boundary.

## Validation contract

Ordinary verification must cover:

- V1 through V6 migration and immutable activation constraints;
- pre-activation exclusion and post-activation recovery;
- existing snapshot exclusion;
- `AVAILABLE`, `MISSING`, and `INVALID` materialization;
- two concurrent reconcilers with one candidate and `SKIP LOCKED` behavior;
- forced rollback followed by successful retry;
- standalone post-commit materialization regression;
- bounded log content and absence of forbidden identifiers or payload data;
- no queue, job, outbox, lazy read creation, or history backfill;
- existing finish and full Backend regression.

A separate exact-commit harness will prepare a JVM kill/restart scenario. It
must use pinned local dependencies, synthetic data, a disposable database, a
reviewable process-block point, sanitized output and deterministic cleanup. Its
first execution remains a HUB gate after static review and is not ordinary
implementation validation.

## Deferred work

This decision does not add a public or admin repair API, historical backfill,
source correction revision, GPS anomaly or client discrepancy policy,
performance or load claim, AI, reflection, report, mission, or evaluation
behavior. It does not claim a retry SLO, production deployment, or exactly-once
execution.
