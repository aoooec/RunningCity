# ADR 0010: Immutable coaching readiness activation

- Status: Accepted for `RCV2-21`
- Date: 2026-09-03
- Readiness contract: `RCV2-COACHING-READINESS-001`
- Depends on: ADR 0006, ADR 0007, and ADR 0009

## Context

An eligible completed phone run has two independently persisted inputs before a
future coaching request can be frozen:

- one immutable distance snapshot for the terminal finish fingerprint; and
- one terminal reflection decision, optionally accompanied by the exact first
  submitted reflection version.

Either source can become available first. The best-effort finish adapters can be
lost when a process stops, and a late reflection must not change the decision
used by the current coaching cycle. The existing AI recovery tables cannot
represent this boundary: their input and worker are restricted to the legacy
`V1_REPORT_COMPAT` contract.

## Decision

### Readiness is separate from execution

RCV2-21 records an immutable readiness source set. It does not create or mutate
an AI input, job, attempt, report, proposal, or mission. Provider execution and
the transition to a pending coaching job remain disabled until their separately
owned input, routing, result, and cutover contracts are approved.

The readiness contract has its own immutable database activation time. Automatic
processing is limited to finalized `NORMAL` + `PHONE` sessions with the V1
terminal finish fingerprint whose persisted reflection wait start is at or
after that activation. The wait start is the copied finish-acceptance timestamp;
current `run_session.updated_at` is not an activation test after the lifecycle
has started. Historical sessions are not scanned or lazily backfilled.

### Exact immutable source set

There is at most one source set per `(session_id, readiness_contract_version)`.
It stores and relationally binds:

- the owner, session, terminal finish schema and digest;
- the exact immutable distance snapshot and its contract;
- the reflection terminal reason and database decision time; and
- for `SUBMITTED`, reflection version 1 with the same database timestamp.

`AVAILABLE`, `MISSING`, and `INVALID` distance snapshots all mean that the
distance source decision is complete. This does not make a missing or invalid
distance usable for a proposal. The future capability and envelope policies
must fail closed for an unusable value.

`SKIPPED_BY_USER` and `TIMED_OUT` source sets contain no reflection version
reference. A reflection submitted after either terminal decision is retained by
ADR 0009 but is not selected for this source set. A later edit after
`SUBMITTED` is likewise ignored: the current cycle remains pinned to version 1.

Composite foreign keys bind the copied identities without cross-table `CHECK`
expressions. Child references use deferred `NO ACTION`: deleting a referenced
snapshot or terminal version alone fails at commit, while deleting the parent
session can retain the existing whole-session cascade lifecycle. Source-set
rows reject updates while retained.

### Transaction and recovery

An activation transaction locks one eligible parent and joins the exact current
snapshot and terminal reflection source. It inserts with a unique first-winner
constraint. A concurrent loser reads the winner and compares every immutable
field; a mismatch is a bounded invariant failure and never updates the row.

Best-effort calls run only after the source-owning transaction has returned and
catch bounded failures. They cannot roll back finish, distance, or reflection.
A database reconciler handles one candidate per invocation with
`FOR UPDATE SKIP LOCKED`:

1. initialize one eligible missing reflection wait window;
2. terminalize one due reflection wait; and
3. activate one complete source set.

Each operation is a short transaction. Lock contention is a no-op, rollback
leaves the source discoverable, and a later invocation retries. No unbounded
loop, lease, queue, placeholder job, or mutable lane row is introduced.

### Deterministic future ordering

The source set has a database `ready_at` and opaque monotonically increasing
identity. An owner-scoped index orders `(owner_user_id, ready_at,
source_set_id)`. A future input freezer must claim in that order and enforce its
own terminal-job predecessor rule. RCV2-21 provides only this immutable ordering
primitive; it does not reserve a job or implement execution state.

### Legacy coexistence and future cutover

Legacy asynchronous reporting and `RUN_REPORT_COMPAT` recovery remain unchanged.
A readiness source set has no provider or report side effect, so it can coexist
with either current mode.

Before a coaching job can become pending, a later gated change must deploy a
separate immutable execution activation and a persisted per-session generation
contract. That selector must make the existing V1 path and the new coaching path
mutually exclusive. A mutable application property by itself is not a safe
rolling-deployment boundary.

## Failure and privacy boundary

Logs contain only fixed event names and bounded error codes. They exclude user
and session identifiers, reflection notes, GPS or route values, finish and input
digests, canonical payloads, exception messages, and stack traces. Public status
and retry APIs are not added.

## Consequences and deferred work

This decision gives a crash-recoverable, reproducible readiness boundary without
premature execution infrastructure. It deliberately does not define the frozen
coaching input, target envelope, carryover, provider, result persistence,
proposal, mission, evaluation, public status, historical backfill, performance
claim, or production deployment. Those remain with `RCV2-30`, `RCV2-32`,
`RCV2-41`, `RCV2-20`, `RCV2-23`, and `RCV2-15` as applicable.

Implementation stops if exact source binding requires changing existing V1 AI
behavior, creating a coaching job, adding a mutable lane, or broadening the
accepted data and execution contracts.
