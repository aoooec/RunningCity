# RunningCity V2 Product Brief

Status: distance-only first completion accepted; production rollout remains separate
Scope: post-run coaching loop
Related work items: `RCV2-01` V1 behavior baseline, `RCV2-03` coaching-input contract, `RCV2-04` public-data policy, and `RCV2-43/45` deterministic browser evidence

Section 5 describes the longer-term V2 direction. Section 6 and the first-completion gate describe the accepted, implemented distance-only slice. Deferred extensions remain explicit and are not claimed as implemented, validated, deployed, or device-tested.

## 1. Purpose

RunningCity combines running records with game progression, daily and weekly missions, character customization, and post-run AI feedback. V2 focuses on one product gap: a generated report does not yet become a durable, user-controlled coaching loop whose result can be verified on a later run.

V2 turns a completed run into a versioned coaching input, an optional validated mission, a deterministic result, and evidence that can be reproduced without exposing personal running data.

This brief separates the long-term V2 vision from the first verifiable vertical slice. Completing the first slice does not by itself mean that every V2 expansion or public evidence task is complete.

## 2. User problem

A post-run report becomes an actionable coaching loop only when:

- generation remains observable and recoverable across timeout, retry, duplicate request, and server restart scenarios;
- the user can distinguish waiting, processing, recoverable, final-failure, and success states;
- an AI-generated target stays within facts and ranges that the server can verify;
- accepting, maintaining, or declining a target is represented as an explicit user decision;
- a later run is evaluated against the same versioned facts used to create the target;
- analysis and AI failures remain isolated from the core run-completion path;
- public logs, fixtures, and evaluation artifacts exclude sensitive running data.

## 3. Target user

The first slice targets a recreational RunningCity user who:

- completes a normal phone-originated run;
- wants short post-run feedback and an optional next-run target;
- may accept a new target, keep the previous target, or receive no mission;
- expects the next eligible run to be evaluated consistently;
- needs progress to remain under explicit user control.

The feature is not a medical service or a personalized clinical training plan.

## 4. V1 and V2 timeline

RunningCity V1 was developed in 2025 as a six-person team project. After that team project ended, the V2 follow-up improvement began in 2026 to strengthen the reliability, recoverability, and actionability of the post-run experience.

### Existing V1 product

The implementation baseline for this brief is commit `815649e`. It records phone and watch runs, stores GPS and summary data, displays monthly and detailed running history, generates a free-text AI report, and supports existing daily and weekly missions and rewards. V1 does not contain the structured coaching proposal, decision, or evaluator contract specified below.

The original phone flow was manually exercised on a physical phone during development. Existing watch evidence is limited to the artifacts that remain in the repository. These observations are historical baseline evidence; they do not claim that V2 changes have been revalidated on current phone and watch hardware.

`RCV2-01` separately owns reproduction of V1 AI-report success, delay,
failure, regeneration, and process-loss behavior with synthetic dependencies.
Any local-only run remains separate from the earlier physical-device
observations and is not verified publication evidence or live-provider
evidence.

### V2 follow-up improvement

V2 is a follow-up reliability and product-loop improvement. It preserves the original product timeline and existing client contracts while adding versioned analysis, reflection, durable generation, validated coaching proposals, explicit decisions, deterministic evaluation, and reproducible evidence.

## 5. Full V2 vision

```text
Run A completes
→ the server validates stored run data and freezes a versioned analysis snapshot
→ the user submits a reflection or explicitly skips it
→ a durable AI job produces a validated report and, when safe, a mission proposal
→ the user accepts the proposal, keeps the previous target, or receives no mission
→ when the user selects a target, one coaching mission becomes ACTIVE
→ a later eligible Run B is evaluated by the server
→ the result appears in the run result and monthly history
→ Run B evaluation and the new reflection become inputs to the next coaching cycle
```

AI writes a report and proposes within a server-defined capability. The server owns validation, state transitions, eligibility, and mission evaluation.

## 6. First verifiable vertical slice

### 6.1 Representative path and compatibility

The automated end-to-end path uses:

- the React client in a browser mobile viewport;
- a mocked `AndroidBridge`;
- a synthetic payload for the backend-supported
  `NORMAL + PHONE + CREATE_THEN_FINISH` contract;
- the real backend and database;
- a deterministic fake AI adapter.

Run origin is defined by session mode, capture device, and ingestion route.
Known Entry create/finish variants and watch create/finish or upload payloads are
synthetic regression fixtures for existing completion and result contracts.
They do not enter the new coaching-generation or mission-evaluation loop in
the first slice. The current React normal-run screen is not itself evidence of
a completed server-backed phone path; the representative path is supplied by
the mock bridge and synthetic contract fixture.

Physical-device testing is a later smoke test when suitable hardware is available. Its absence is recorded as a limitation rather than hidden or replaced by mock evidence.

### 6.2 Reflection

After a run, the user can record:

- perceived effort;
- satisfaction;
- an optional note;
- an explicit skip.

The server waits for 30 minutes from a persisted `reflection_wait_started_at`. Closing the app does not mean skip. The terminal reason is one of `SUBMITTED`, `SKIPPED_BY_USER`, or `TIMED_OUT`.

A reflection submitted or edited after the terminal decision is retained. It does not silently regenerate a report that has already started or completed. The distance-only first completion does not carry a late reflection into a later coaching input. A versioned carryover selection contract remains a follow-up extension so retained history cannot silently alter an already frozen cycle.

### 6.3 Versioned analysis snapshot

The first completion derives and records:

- distance;
- metric-level provenance, quality, and reason;
- schema and calculator versions.

Duration and average pace remain run-result and history display facts when measured, but are not coaching capability or mission inputs in this completion. The first mission catalog has exactly one condition:

- `distance >= target`;

Duration missions, `AND`, `OR`, upper-time limits, segment search, and “N km within M minutes” are follow-up extensions.

### 6.4 Server-bounded target range

The server calculates a versioned distance range rather than a list of mission candidates. The range is based on verified current and recent distance, reflection, eligible prior evaluation, data quality, and a versioned policy.

The previous AI proposal is never used as the capability baseline. The range is constrained by:

- a per-session progression limit;
- a rolling-window progression limit;
- an absolute product limit;
- metric quality and calculability.

Reflection is one bounded input to the range policy, never a direct instruction to increase a target. Easy or satisfied signals are only evidence that may permit consideration of growth; they never increase a target automatically. A hard-effort or dissatisfied signal cannot justify growth, so its envelope direction is maintain or reduce. Conflicting mixed combinations are resolved by versioned policy fixtures and may only narrow that direction. Explicit skip and timeout never permit an increase above the verified baseline.

Exact numerical limits are approved in a small policy-fixture checkpoint before the range policy is implemented. They are not guessed in this brief and are not presented as medical safety guarantees.

Profile goals are excluded from capability calculation and from the distance-only decision transaction. Profile-goal synchronization and the canonical source for a future minimum-duration mission require separately versioned contracts before implementation.

### 6.5 Durable AI boundary

Generation is represented by a persistent job with explicit waiting, pending, processing, `Job.FAILED_RETRYABLE`, `Job.FAILED_FINAL`, and `Job.SUCCEEDED` semantics. Duplicate requests, bounded provider calls, limited retry, and restart recovery must not create duplicate jobs or results.

The AI receives a frozen coaching input and the server-computed range. It may choose values inside that range and provide a user-facing reason linked to allowlisted evidence. It cannot invent an unsupported metric, operator, value, medical claim, or evidence reference.

When a safe range exists, a proposal is required. A valid output creates the proposal and ends in `Job.SUCCEEDED`. If a completed model response omits that required proposal or fails schema, domain, range, or evidence validation, the job stores no proposal and ends in `Job.FAILED_FINAL` with a stable `VALIDATION_*` reason; the first slice offers no manual retry for this state. A transient provider or infrastructure failure ends in the distinct `Job.FAILED_RETRYABLE` state and may use the bounded durable retry contract. When the server cannot calculate a safe range, the job stores a report and stable `no_proposal_reason`, stores no proposal, leaves any existing active mission unchanged, and ends in `Job.SUCCEEDED`; this is a normal report-only result, not a system failure.

### 6.6 Explicit user decision

A valid proposal is immutable. The result screen exposes only actions supported
by its frozen source:

- proposal with a frozen mission source: **Accept** or **Maintain**;
- proposal without a frozen mission source: **Accept** or **Reject**;
- report-only result with a frozen mission source: **Maintain** only; and
- report-only result without a frozen mission source: no mission action.

**Accept** activates the proposal as written. **Maintain** is always an explicit
user action and keeps the frozen previous target without another AI call.
**Reject** declines a source-free proposal without creating a mission. It is not
mission cancellation. A failed-final job has no report-only maintain action.

The immutable `ProposalDecision.type` is `ACCEPT`, `MAINTAIN`, or `REJECT`. Accept marks the proposal accepted. A valid maintain or reject decision leaves the generation job in `Job.SUCCEEDED` and moves only the new proposal to terminal `Proposal.REJECTED`; their immutable decision types remain distinct for idempotency, audit, and product behavior. A validation failure never creates a rejected proposal, because it creates no proposal at all.

If the maintained mission is still active, it stays active. If the frozen source mission is complete, a new mission with the same accepted criteria is created and linked to the source; the completed history is never reopened.

The source mission and its criteria version and hash are frozen with the proposal. A stale or no-longer-allowed source fails closed instead of selecting a different “latest mission” when the button is pressed.

Maintaining or rejecting does not regenerate from the same run. A later eligible
run supplies new evidence for another coaching cycle. No timeout, missing action,
or report-only result silently maintains or recreates a mission.

### 6.7 Deferred profile goal synchronization

Profile goals are separate from the active coaching mission. The distance-only first completion does not read or mutate them during accept or maintain.

A follow-up may let the user synchronize distance, duration, both, or neither. It must keep synchronization explicit and apply any selected profile mutation with the mission transition in one idempotent transaction. No profile goal may change automatically.

That extension first needs an approved profile-version and nullable duration-goal storage contract; existing users must remain unset until they explicitly choose a value, with no fabricated migration value.

### 6.8 Mission lifecycle and evaluation

There is at most one active coaching mission per user. A mission is not automatically replaced or expired. The first completion produces `COMPLETED` and `REPLACED` terminal transitions. `CANCELLED` remains a reserved lifecycle state, but no user-facing active-coaching-mission cancel action is included in this completion.

- `MET` transitions the active mission to `COMPLETED`.
- `NOT_MET` leaves it active.
- `UNVERIFIABLE` leaves it active and explains why the session could not be used.
- explicit replacement transitions the old mission to `REPLACED`;
- a future explicit cancellation action may transition it to `CANCELLED` under a separately approved owner/idempotency contract.

Only a finalized `NORMAL + PHONE + CREATE_THEN_FINISH` session that started
after mission activation is eligible in the first slice. A late upload of an
older run cannot satisfy a newer mission.

The result screen and monthly history use the same stored evaluation history. The monthly view distinguishes:

- `NO_RUN`;
- `RUN_COMPLETED`;
- `COACHING_MISSION_COMPLETED`.

`NOT_MET` and `UNVERIFIABLE` are not presented as a failed run.

## 7. User-visible state summary

| Situation | Result | Available user action |
|---|---|---|
| Reflection is still open | Waiting for reflection | Submit or explicitly skip |
| Reflection deadline passed | Generation continues from run data | View generation status |
| Safe range and valid output | Report and proposal | Accept, reject, or maintain when an eligible frozen source exists |
| No safe range | Report-only success with a reason | Read the report; existing mission is unchanged |
| Retryable provider failure | Recoverable generation failure | Retry when allowed |
| Invalid AI output | Final validation failure; no proposal | Read the reason; no manual reroll |
| Later eligible run is `MET` | Mission completes | View result and monthly history |
| Later run is `NOT_MET` or `UNVERIFIABLE` | Mission remains active | Keep the same target for another eligible run |

## 8. Product and technical invariants

The V2 implementation and its completion evidence must satisfy all of the following:

1. Core run, GPS, and existing reward persistence do not roll back because analysis, reflection, AI, or coaching post-processing fails.
2. AI only proposes within a server-computed, versioned range; the server validates and evaluates.
3. The same accepted criteria, analysis snapshot, and evaluator version produce the same result.
4. Accept, maintain, and reject decisions are explicit and idempotent.
5. A new proposal never silently replaces an active mission.
6. There is at most one active coaching mission per user.
7. `NOT_MET` and `UNVERIFIABLE` do not end the active mission.
8. Late historical uploads do not retroactively satisfy a newer mission.
9. AI and the evaluator consume the same versioned analysis contract.
10. Instantiated full prompts, stable user identifiers, preference values, reflections, raw locations or GPS, heart-rate records, credentials, and provider error bodies do not appear in application logs or public evidence.
11. Existing phone, watch, daily mission, weekly mission, and monthly-history contracts remain compatible unless a separately approved change says otherwise.

## 9. Deferred after the first slice

- minimum-duration missions, including a versioned canonical duration source;
- distance or duration profile-goal synchronization and profile versioning;
- a user-facing active coaching mission cancel action;
- versioned late-reflection carryover into a later coaching input;
- pace, cadence, or heart-rate mission conditions;
- pace and cadence stability from raw time-series data;
- formal cadence and heart-rate cross-validation as coaching context;
- Entry and watch-ingestion sessions in the coaching loop;
- “N km within M minutes,” segment, split, upper-time, or `OR` conditions;
- multiple proposals and broad mission-template catalogs;
- automatic multi-provider routing and live provider comparison;
- automatic regeneration after a late reflection edit;
- automatic mission expiry;
- notifications, reminders, streaks, and additional currency or experience rewards;
- high-throughput multi-server worker orchestration;
- large evaluation corpora and large usability studies;
- comprehensive legacy authentication and security redesign;
- physical Android and Wear OS smoke tests after V2 changes, when hardware is available.

Deferred work is reconsidered from first-slice evidence. It is not silently treated as complete.

## 10. Non-goals

- medical diagnosis, injury assessment, or personalized heart-rate-zone prescription;
- automatically evaluating an unmeasured condition such as breathing comfort;
- real-time AI coaching during a run;
- replacing the existing daily and weekly mission economy;
- granting additional currency or experience for coaching missions in the first slice;
- treating user acquisition as a feature-completion criterion.

## 11. Completion boundaries

### Distance-only first completion

The accepted first completion is the distance-only product flow. Its end-to-end state flow uses the real client surface and backend with synthetic fixtures and a deterministic fake AI adapter. Automated tests reproduce:

- reflection submit, skip, and timeout;
- report-only and proposal success;
- accept, maintain, reject, and replace decisions;
- deterministic `MET`, `NOT_MET`, and `UNVERIFIABLE` outcomes;
- duplicate requests, retryable failures, final validation failures, and restart recovery;
- the declared mode/device/ingestion-route completion compatibility fixtures;
- existing daily and weekly mission behavior and monthly-history regression checks;
- failure isolation across the core completion, coaching job, validation, and evaluation boundaries;
- the client and backend state flow without depending on a live provider.

Separately recorded provider/model/prompt regression evidence may qualify a selected AI configuration, but it does not prove production wiring, deployment, credentials, or device behavior. Those rollout checks remain outside this completion.

This is not the declaration that all V2 public evidence is complete.

### V2 public and evidence complete

Public completion additionally requires reproducible setup, architecture and state documentation, versioned evaluation and fault-injection results, privacy-safe observability, bounded usability findings, and an evidence index whose claims match the implementation.

## 12. Known limitations at draft time

- Numerical metric tolerances, range caps, provider timeouts, retry counts, and evaluation thresholds are deliberately owned by versioned pre-code or pre-execution checkpoints rather than this product brief.
- Production Spring AI wiring, credential availability, security audit, deployment, and canary behavior are not claimed by the deterministic completion evidence.
- Physical-device behavior after V2 changes remains unverified until a separate hardware smoke test is run.
- The first slice evaluates only finalized
  `NORMAL + PHONE + CREATE_THEN_FINISH` sessions in the coaching loop.
- Duration missions, profile-goal synchronization, active coaching mission
  cancellation, and late-reflection carryover remain explicit follow-up work.
