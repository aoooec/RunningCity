# ADR 0004: Phone finish terminal idempotency

- Status: Accepted
- Date: 2026-09-02
- Predecessor: `d09793081d4ee8dde6475ffa81841f2749374e24`

## Context

An owned phone run can currently be finished more than once. The repository locks the
owner/session row, but every call overwrites the terminal summary and record JSON. The
recovery AI input is already immutable, so a later overwrite can make the current run
summary disagree with the frozen AI input/report. The controller also invokes the AI
router after every successful service call.

The API needs retry safety without introducing a correction/history workflow.

## Decision

`run_session.end_time IS NOT NULL` remains the terminal marker. Two nullable columns
record the accepted finish representation:

- `finish_payload_schema_version SMALLINT`
- `finish_payload_sha256 CHAR(64)`

`FinishPayloadV1` is a fixed-order UTF-8 JSON representation hashed with SHA-256. It
contains the request start/end times, every summary field, and all GPS, cadence, and
heart-rate fields. Record arrays are ordered by `seq`; duplicate cadence or heart-rate
sequences are rejected. Optional cadence/heart-rate `null` and empty arrays are equal,
GPS altitude `null` is normalized to zero, speed preserves `null` versus zero, and
decimal values use plain notation without insignificant trailing zeroes or signed zero.

The representation excludes authenticated identity, session identity,
`clientSecretKey`, rewards, and the persisted session type/base/device identity.

One owner-scoped `FOR UPDATE` operation returns exactly one outcome:

- `NOT_FOUND`: no owner/session row;
- `FIRST_APPLIED`: an unfinished row is atomically finalized with its V1 fingerprint;
- `IDEMPOTENT_RETRY`: a terminal row has the same version and fingerprint;
- `CONFLICT`: a terminal row differs or has no verifiable legacy fingerprint.

Only `FIRST_APPLIED` may write GPS/route data, create the recovery job, or invoke the
post-transaction AI router. `IDEMPOTENT_RETRY` returns the existing standard HTTP 200
response without mutation. `CONFLICT` reuses `SESSION_FINALIZED` (`RUN_4091`).

## Migration and compatibility

Existing finalized rows are intentionally not backfilled. The original request cannot
be reconstructed reliably after coordinate transformation, REAL speed storage, altitude
coercion, and JSON normalization. Their fingerprint columns remain null and every
re-finish fails closed with `RUN_4091`. Existing unfinished rows receive a V1
fingerprint on their first accepted finish.

The migration stores no canonical payload, avoiding a second copy of GPS and health
records. A future versioned correction/history design may introduce a separate immutable
snapshot, but is outside this correction.

## Consequences

- Identical sequential or concurrent retries converge on one mutation and one set of
  side effects while all callers receive HTTP 200.
- A different sequential or concurrent retry cannot change terminal state and receives
  HTTP 409.
- Current summary data cannot newly diverge from the recovery AI input frozen on the
  first accepted finish.
- Legacy async AI dispatch remains non-durable. An idempotent retry does not dispatch it
  again; a durable outbox or recovery-only cutover is a separate change.
