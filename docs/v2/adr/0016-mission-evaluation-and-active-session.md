# ADR 0016: Active coaching session and mission evaluation boundary

- Status: Accepted for RCV2-40, RCV2-42, and RCV2-41
- Decisions: PD-183 and PD-184
- Evaluator contract: `RCV2-MISSION-EVALUATOR-001`
- Input schema: compatible `RUN_COACHING_V1` schema version 2

## Context

An allowlisted coaching session currently freezes its generation lane at the
original server-side create, but it does not freeze the active coaching mission
that existed at that moment. Selecting a mission at finish or input-freeze time
would be incorrect when a user replaces a mission while a run is open. The
client-provided run start time is not a server authority for this race.

A user can also create more than one unfinished selected session. That makes a
single start boundary and recovery target ambiguous. Finally, readiness can
currently freeze an input as soon as distance and reflection are terminal; it
has no mission-evaluation prerequisite.

## Decision

### One open selected session

Only `COACHING_V1 + NORMAL + PHONE` sessions use this guard. Their create
transaction locks the owner row first. If that owner already has an open
selected session, creation fails with a stable conflict and inserts nothing.
A partial unique database constraint is the final race defense. Entry, watch,
and legacy sessions retain their existing behavior.

The owner may read the current open selected session and may explicitly cancel
it. Cancellation is terminal, idempotent for the same session, and competes
with finish as a single-row terminal transition. It never deletes the run,
expires automatically, attaches another device, or mutates a bound mission.
Cancelled sessions cannot start reflection, distance analysis, evaluation,
input, job, or result processing.

### Mission at start

The same selected-create transaction records the exact currently active
coaching mission, or null when none exists. Mission decisions use the same owner
row as their first lock, so create and accept/replace/maintain have a total
order. The binding is immutable and forward-only; existing sessions are not
backfilled. Client start time is retained as run data but is not the mission
activation authority.

### Deterministic evaluation

After the exact terminal distance snapshot exists, a versioned pure evaluator
uses only the bound immutable mission criteria and that snapshot:

- `AVAILABLE` and canonical metres greater than or equal to the target is
  `MET`;
- `AVAILABLE` below the target is `NOT_MET`;
- `MISSING` is `UNVERIFIABLE / DISTANCE_MISSING`; and
- `INVALID` is `UNVERIFIABLE / DISTANCE_INVALID`.

There is no tolerance, client-summary fallback, route recalculation, or hidden
threshold. The immutable evaluation copies the mission criteria identity,
snapshot identity and result, evaluator version, outcome, reason, and whether
this evaluation applied the mission completion transition.

Evaluation and mission transition serialize on the owner row. Every session
retains its deterministic condition result, but only one `MET` evaluation may
move an active mission to `COMPLETED` and set `completion_applied=true`. A later
concurrent `MET` remains `MET` with `completion_applied=false`; it does not
create a second completion event.

### Ordering and next input

Core finish, GPS, route, and reward persistence commits before coaching
post-processing. The post-commit order is distance snapshot, mission
evaluation, then readiness/input freeze. Readiness requires either no mission
binding or the matching terminal evaluation. Direct invocation and bounded
reconciliation obey the same gate, so a process loss cannot freeze an input
before evaluation and a later retry converges on the same row.

`RUN_COACHING_V1` schema version 2 adds an exact prior-evaluation branch. A
session with no bound mission freezes `NOT_APPLICABLE`; an evaluated session
freezes the relationally bound criteria, snapshot, outcome, reason, and
evaluator version. Schema version 1 rows remain replayable and retryable without
reinterpretation. Provider projection exposes only the approved evaluation
facts, not internal identifiers.

The mission-action source is stricter than the informational prior evaluation.
It is present only when the exact evaluated mission is still active, or when
this session's `MET` evaluation applied its completion. A mission completed by
another session, replaced, or cancelled is never guessed as a maintain source.

## Non-goals

This change does not add the React result screen, monthly UI, Entry/watch
coaching eligibility, automatic expiry, cross-device continuation, backfill,
duration/pace/heart-rate evaluation, profile synchronization, live-provider
calls, deployment, or career artifacts.
