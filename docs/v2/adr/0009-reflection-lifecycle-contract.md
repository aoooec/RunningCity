# ADR 0009: Reflection lifecycle and immutable versions

- Status: Accepted for `RCV2-10`
- Date: 2026-09-03
- Depends on: ADR 0008 owner-scoped run resource guard

## Context

The first coaching slice waits up to 30 minutes after an eligible run is
accepted, then continues after a reflection is submitted, explicitly skipped,
or timed out. App closure is not a skip. A late submit or edit remains useful
for a later coaching input, but must not reopen the decided cycle or regenerate
its report.

The existing dirty prototype stores one mutable reflection row and accepts a
caller-provided user ID. It has no terminal lifecycle, immutable versions,
retry identity, or concurrent-decision contract and is not an implementation
source.

## Decision

### Lifecycle and eligibility

`run_session` stores four nullable lifecycle columns:

- `reflection_wait_started_at`;
- `reflection_deadline_at`;
- `reflection_terminal_reason`, one of `SUBMITTED`, `SKIPPED_BY_USER`, and
  `TIMED_OUT`;
- `reflection_terminal_at`.

All four columns are null for sessions outside this lifecycle. A lifecycle may
exist only for a finalized `NORMAL` + `PHONE` run carrying the current V1
terminal finish fingerprint. The deadline is exactly 30 minutes after the
persisted wait start. `SUBMITTED` and `SKIPPED_BY_USER` occur strictly before
the deadline; the exact deadline and later are `TIMED_OUT`.

The terminal reason is decided once and never reopened. App closure, a read,
and transport loss do not change it.

### Immutable reflection versions

`run_reflection_version` stores append-only versions keyed by
`(session_id, version_no)`. Every accepted new command has a UUID command ID,
perceived effort from 1 through 5, satisfaction from 1 through 3, an optional
normalized note, and a database-server timestamp. The command ID is unique per
session.

The note is stripped of leading and trailing Unicode whitespace. An empty
result becomes null; otherwise at most 500 Unicode code points are retained.
Internal content is not transformed. Reflection notes, stable owner/session
identifiers, command IDs, and complete request or response payloads must not be
logged or placed in public evidence.

The first reflection version accepted before the deadline and its `SUBMITTED`
terminal decision are written in one transaction. Later edits append versions.
A submit after `SKIPPED_BY_USER` or `TIMED_OUT` also appends a version but never
changes the terminal decision and never creates or reactivates an AI job or
report.

### Ownership and HTTP resource

The owner-facing resource is `/v2/sessions/{sessionId}/reflection`.
`CurrentUser.requireUserId()` is its only identity source; request, path, and
body user IDs are not accepted.

- `GET` joins the reflection child to its owned finalized parent in the same
  SQL statement. Foreign, unknown, incomplete, and ineligible sessions share
  one not-found response. An eligible finalized session whose lifecycle was
  not initialized returns service unavailable.
- `PUT` requires a UUID `Idempotency-Key`. The same key and same normalized
  payload performs no mutation and returns the current resource representation,
  whose `latestVersion` can be newer than the retried command. Reusing the key
  with different normalized content is a conflict. A new command appends the
  next version while the owned parent lock is held.
- `POST .../skip` makes an explicit pre-deadline skip. Repeated skip is a
  successful no-op. A submitted, timed-out, or already-due lifecycle conflicts.

Mutation services acquire ADR 0008's owned finalized parent lock inside the
same writable caller transaction as every lifecycle/version change. After that
lock is acquired, the database `clock_timestamp()` is read exactly once and
reused for the whole decision. Transaction-start time and application clocks
are not decision authority.

RCV2-10 exposes an internal single-session `transitionTimeoutIfDue` operation.
It adds no public timeout endpoint, scan, or scheduler.

### Finish isolation and wait origin

Reflection persistence is not added to the core finish transaction. Only an
eligible `FIRST_APPLIED` phone finish invokes a bounded adapter after the core
transaction returns. The adapter starts the lifecycle in its own transaction,
and its failure cannot change the successful finish response or database
result.

The wait does not start at adapter invocation time. The bootstrap statement
attempts to lock the row with `FOR UPDATE SKIP LOCKED`. Lock contention is a
bounded no-op: finish processing continues, the lifecycle remains unavailable,
owner reads return service unavailable, and `RCV2-21` reconciliation retries
later. When the row is claimable, the statement materializes the pre-update
`run_session.updated_at` left by the finish transaction, copies it to
`reflection_wait_started_at`, and derives the deadline from that value. The
existing `BEFORE UPDATE` trigger may then update `run_session.updated_at`; the
materialized value remains the wait origin. A null guard makes retry and delayed
reconciliation idempotent without moving the original window.

At this decision point, terminal finish is the only product update of
`run_session`. A new update path before lifecycle bootstrap invalidates the
timestamp-source assumption and requires a dedicated immutable finish-accepted
timestamp before that path is accepted.

## Consequences and boundaries

This slice persists and exposes reflection lifecycle and versions only. It does
not scan deadlines, schedule work, create or activate AI jobs, freeze coaching
inputs, select carryover, regenerate reports, call a provider, create proposals
or missions, evaluate runs, change clients, or rewrite legacy authentication.
Those remain with `RCV2-21`, `RCV2-32`, `RCV2-41`, and their downstream issues.

