# ADR 0017: Distance-only first completion scope

- Status: Accepted for the first completed V2 implementation slice
- Decision date: 2026-09-06
- Evidence: `docs/v2/rcv2-43-45-distance-coaching-e2e-evidence.md`

## Context

The implemented and deterministically verified vertical slice closes the core
post-run loop for a distance target: immutable input, durable generation,
explicit user decision, one active mission, later-run evaluation, and result
and monthly presentation. Earlier planning text also placed duration missions,
profile-goal synchronization, active mission cancellation, and late-reflection
carryover inside the first-slice boundary. Those items require new source,
versioning, transaction, or lifecycle policy choices and are extensions rather
than prerequisites for the verified distance loop.

## Decision

Adopt the current distance-only coaching V2 slice as the first completed
implementation scope. It includes:

- finalized normal phone create/finish runs;
- distance availability with no-GPS represented as
  `UNVERIFIABLE/DISTANCE_MISSING`, never as a synthetic zero;
- submitted, skipped, and timed-out reflection terminals;
- frozen distance input, server-bounded proposal or report-only output, durable
  retry/final-failure/restart recovery, and validated evidence references;
- explicit accept, maintain, reject, and replace behavior;
- deterministic `MET`, `NOT_MET`, and `UNVERIFIABLE` evaluation;
- active-mission, detailed-result, and monthly-history presentation.

This decision is an implementation and deterministic-validation boundary. It
does not claim production deployment, production Spring AI wiring, credential
availability, a security audit, or physical-device validation.

## Deferred extensions

- **Minimum-duration missions.** A follow-up must choose and version the
  canonical pause-aware or wall-clock duration source, envelope policy, and
  evaluator fixtures before duration becomes a mission capability.
- **Profile-goal synchronization.** A follow-up must define profile versioning,
  nullable duration-goal storage, stale-write behavior, and an atomic,
  idempotent decision-plus-profile transaction. Profile goals remain excluded
  from capability calculation and unchanged by current decisions.
- **Active coaching mission cancellation.** A follow-up must define owner
  authorization, idempotency, races with finish/evaluation/replacement, and the
  client action. The reserved `CANCELLED` state is not proof of that flow.
- **Late-reflection carryover.** Late versions remain retained history but do
  not affect an already frozen cycle or a later input. A follow-up must define
  deterministic eligibility and version selection before carryover is enabled.

These items are not hidden omissions and are not needed to establish the
stability of the distance-only loop. They remain candidates for separately
approved product extensions.

## Completion and non-goals

The distance-only completion gate requires the deterministic user-visible flow,
failure isolation, restart recovery, owner boundaries, database invariants, and
privacy-safe evidence already enumerated in the product brief and RCV2-43/45
evidence. The four deferred extensions are not part of that gate.

Production wiring, secrets, deployment, canary traffic, hardware smoke tests,
resume/portfolio text, additional mission metrics, and new reward behavior are
non-goals of this scope decision.
