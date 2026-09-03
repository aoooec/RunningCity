# ADR 0012: Immutable first-slice coaching input

- Status: Accepted for `RCV2-32A`
- Decision: `PD-148`
- Input kind: `RUN_COACHING_V1`
- Schema version: `1`
- Envelope policy: `RCV2-DISTANCE-ENVELOPE-001`

## Context

ADR 0010 freezes the exact current readiness source set, and ADR 0011 defines a
pure distance envelope. A future provider request still needs one immutable
input that joins those contracts without reading mutable preferences or
reselecting historical distance evidence on retry.

The existing `ai_generation_input` table is retained as the common input and
trace identity. Its legacy `V1_REPORT_COMPAT` branch remains unchanged. This
decision adds a second kind-specific schema but does not create a job, attempt,
report, proposal, mission, API, provider call, or client behavior.

The executable canonical fixture is
[`coaching-input-001.json`](../fixtures/coaching-input-001.json).

## Current source

`RUN_COACHING_V1` freezes exactly one immutable readiness source set, including:

- owner and source session;
- terminal phone-finish schema and digest;
- source run start;
- exact `RCV2-DISTANCE-SNAPSHOT-001` snapshot identity, outcome, reason, and
  optional whole-metre value;
- terminal reflection reason and decision time; and
- for `SUBMITTED`, exact reflection version 1, its database timestamp,
  perceived effort, and satisfaction.

The reflection note is never selected. The current source set and run start are
bound by composite foreign keys. A missing current start is an invariant failure
and does not create an input.

## Prior 30-day anchor

An anchor is considered only when the current distance is `AVAILABLE` and the
pure envelope result computed without an anchor has direction
`INCREASE_ALLOWED`. Report-only, `MAINTAIN_ONLY`, and
`REDUCE_OR_MAINTAIN` inputs freeze `NOT_APPLICABLE` without waiting for
historical snapshots.

For an increase candidate, the selector considers the same owner in the
half-open run-start window:

```text
[current run start - 30 days, current run start)
```

The current session is explicitly excluded. A historical run belongs to the
completeness set only when it is a finalized `NORMAL` + `PHONE` row with a V1
finish fingerprint whose terminal database update is at or after the immutable
`RCV2-DISTANCE-SNAPSHOT-001` activation. This is the accepted durable proxy for
the current create-then-finish path; no independent ingestion route is invented.

Every run in that set must have its exact terminal snapshot in `AVAILABLE`,
`MISSING`, or `INVALID` state before freezing continues. Incomplete history is a
normal bounded no-op and remains discoverable. It must not be represented as an
empty window.

Only `AVAILABLE` snapshots compete for the anchor. The selector orders by whole
metres descending, then run start descending, then session ID descending. It
freezes `SELECTED` with the exact snapshot composite identity and value, or
`NONE_IN_WINDOW` after completeness proves there is no available candidate.

A selected anchor uses a deferred `NO ACTION` foreign key. Deleting that
historical snapshot while the input is retained is rejected. Deleting the
current source session follows the existing whole-session cascade, in which the
input and its current source set disappear together.

## Canonical representation

The canonical payload contains only:

- input kind and schema version;
- exact current source and distance fact;
- bounded terminal reflection values;
- anchor state and optional selected identity/value;
- the complete server-calculated distance envelope; and
- `profile_goal = NOT_APPLICABLE`.

Carryover, prior evaluation, mission, duration, pace, heart rate, fitness,
mutable preferences, GPS, route geometry, and reflection note are excluded.

The serializer writes UTF-8 JSON with no BOM or insignificant whitespace and a
fixed recursive key order. All quantities and epoch-microsecond timestamps are
base-10 integers. Nullable keys are emitted as JSON `null`; they are never
omitted. The SHA-256 digest covers those exact UTF-8 bytes. The canonical text
and a JSONB semantic mirror are stored together, and the database requires
`canonical_payload_text::jsonb = canonical_payload`.

`input_id`, `input_frozen_at`, source-set `ready_at`, and other
transaction-varying metadata are row metadata outside the canonical payload and
digest. Concurrent freezers for the same source therefore converge on the same
bytes and hash.

## Persistence and recovery

The existing `(session_id, input_kind)` unique constraint remains the
idempotency key. A creator inserts with `ON CONFLICT DO NOTHING`. A loser reads
the retained row and succeeds only when every relational source column,
canonical text, and digest equals its candidate. A mismatch is an invariant
failure and never updates the winner.

The current source-set row is claimed with a bounded `FOR UPDATE SKIP LOCKED`
primitive. Direct activation invokes freezing only after the readiness
transaction returns. Failure therefore cannot roll back readiness. A scheduled
reconciler processes at most one missing input per invocation; rollback,
contention, and a lost direct hook leave the source set discoverable.

This contract claims at most one retained input per semantic identity and
idempotent reuse. It does not claim exactly-once calculation or handler
execution.

## Deferred boundary

`RCV2-31A` may read and validate this input through a separately approved
allowlist mapper. AI execution remains disabled. The stored source identifiers,
finish digests, canonical digest, database timestamps, and other internal trace
fields must not be forwarded to a provider merely because they occur in the
immutable database payload.
