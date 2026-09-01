# Finish Trust-Boundary Baseline Evidence Receipt

Status: `CONFIRMED_DEFECT`; local before-evidence only; no production correction

Scope: phone run creation/finish caller identity, persisted ownership, reward authority,
terminal mutation, and frozen AI-input consistency

Data class: synthetic local roles and sanitized aggregate projections only

## 1. Evidence boundary

This receipt preserves the observed Wave 1A characterization result. It does not
re-run the experiment or broaden the result into a production claim. The run used
two synthetic roles, loopback HTTP, a disposable PostgreSQL database migrated by
Flyway, disposable Redis, and a deterministic local provider.

The evidence is bound to:

- exact product base: `0d2c5f9e24cf9bbca149b72ad871333b2ff8cfbe`;
- test-only harness commit: `cfd8a2edc32ae86ee17abe03438030b8f1f2331f`;
- branch: `codex/runningcity-finish-trust-baseline`;
- artifact: `RCV2-FINISH-TRUST-001`;
- run: `20260901T211416Z-4ef77f8d`;
- tree inventory SHA-256:
  `81d74938033708c2e027662774766e5065960b74b97f1503c8af7ed36a361081`.

No real account, external endpoint, credential, restricted sensor value, prompt,
or report body was used as evidence. The original dirty checkout and the isolated
Spring Boot migration branch and raw package were not changed.

## 2. Harness commit and diff

The harness commit is a direct child of the exact product base. Its complete diff
contains only:

1. `.gitignore` — one raw-artifact ignore rule;
2. `tests/test_finish_trust_boundary_baseline.py` — static and classifier tests;
3. `tools/finish_trust_boundary_baseline.py` — one-shot local characterization
   runner.

The commit records `618` insertions and `1` deletion across those three files. It
does not change production Java source, application configuration, migration SQL,
schema, dependencies, API implementation, business rules, fixtures shared by the
existing recovery contract, or provider outcome behavior.

## 3. Observed HTTP boundary

The client sent neither an authorization header nor a cookie. Caller identity came
only from the `userId` query parameter.

| Operation | Synthetic role | HTTP status | Sanitized response category |
| --- | --- | ---: | --- |
| Create phone session | owner A | `201` | JSON envelope with data |
| First finish | caller B | `200` | JSON envelope with data field |
| Second finish of the same session | caller B | `200` | JSON envelope with data field |

The persisted session owner remained A throughout. B and A were distinct synthetic
roles. Therefore the observed successful finish calls demonstrate that the current
HTTP/application boundary did not require the requested caller to match the
persisted owner.

## 4. Sanitized database projections

All values below are deliberately small synthetic markers. Restricted record values
are omitted; only counts and non-identifying aggregate fields are retained.

### 4.1 Before finish

| Projection | Value |
| --- | ---: |
| Owner A exp / credit | `0 / 0` |
| Caller B exp / credit | `0 / 0` |
| Stored GPS / cadence / heart-rate record counts | `0 / 0 / 0` |
| AI input / job / report counts | `0 / 0 / 0` |
| Terminal summary | unset |

### 4.2 After first finish by B

| Stored projection | Value |
| --- | ---: |
| Total steps | `101` |
| Total distance | `1111` |
| Total calories | `11` |
| Duration | `601` |
| Average cadence | `151` |
| Average pace | `541` |
| Elevation | `3` |
| Stored GPS / cadence / heart-rate record counts | `2 / 1 / 1` |
| Stored reward marker | exp `3`, credit `2` |
| AI input / job / report counts | `1 / 1 / 1` |
| Job state | `SUCCEEDED` |

The first frozen input projection matched the first terminal summary for distance,
duration, pace, and elevation. Its canonical SHA-256 was:

`020aa11c2fe7a0f649cc4be37f6c56b9881c0ab14803fcaa46ce73d7ff34e495`

### 4.3 After second finish by B

| Stored projection | Value |
| --- | ---: |
| Total steps | `202` |
| Total distance | `2222` |
| Total calories | `22` |
| Duration | `1202` |
| Average cadence | `152` |
| Average pace | `542` |
| Elevation | `4` |
| Stored GPS / cadence / heart-rate record counts | `2 / 1 / 1` |
| Stored reward marker | exp `3`, credit `2` |
| AI input / job / report counts | `1 / 1 / 1` |
| Job state | `SUCCEEDED` |

The run row changed to the second summary. The frozen input stayed at the first
projection (`1111`, `601`, `541`, `3`) and kept the same canonical SHA-256. There
was still one provider call, one job, and one report. The current run row therefore
no longer matched the immutable input used by the existing AI result.

## 5. Reward deltas

| Boundary | Owner A exp / credit delta | Caller B exp / credit delta |
| --- | ---: | ---: |
| First finish | `+3 / +2` | `0 / 0` |
| Second finish incremental delta | `0 / 0` | `0 / 0` |

The first request's reward marker was applied to the persisted owner rather than
the request caller. The second request supplied a different small marker, but did
not add another reward. This separates two conclusions:

- reward authority is currently client-controlled at the request boundary;
- the existing first-write guard prevented duplicate reward application in this
  run.

## 6. Invariant classification

### Missing invariants

- `unauthenticated_http_boundary`: the tested operations succeeded without an
  authenticated principal or session;
- `owner_match_required`: B finished A's persisted session;
- `server_authoritative_reward`: the request reward marker changed A's balance;
- `terminal_summary_immutable`: the second valid finish overwrote the terminal
  summary;
- `frozen_ai_input_matches_terminal_summary`: after overwrite, the run row and
  first frozen AI input differed.

### Present invariants in this run

- `reward_applied_at_most_once`: the second finish added no reward;
- `single_ai_job_report_after_refinish`: provider call, job, and report counts all
  remained one.

These present observations are narrow local characterization results. They are not
a general proof under concurrency, production traffic, every ingestion route, or
every retry pattern.

## 7. Static root cause

The runtime result matches the inspected code path:

1. the security starter is disabled and the controller accepts caller identity as
   a request query parameter;
2. the controller passes that value to `RunService.finishSession`;
3. the service validates payload data but does not pass caller identity to
   `finishUpdateSessionAndMaybeApplyRewards`;
4. the repository selects and updates by session ID without an owner predicate;
5. the reward source is the finish DTO, while the SQL applies it to the owner read
   from the persisted session;
6. a second finish can update summary columns, while AI job creation returns early
   when the session already has a job, preserving the first input and result.

The ownership/authentication boundary maps to the proposed `RC-AUD` workstream. The
reward and terminal/frozen-input consistency boundaries map to the proposed
`RC-BL` workstream.

## 8. Executed validation

The following results were observed before the one-shot run:

- Python contract/static suite: `24` tests passed;
- complete Backend Gradle test task: `BUILD SUCCESSFUL`;
- diff check: passed;
- product-code, schema, dependency, and shared-fixture diff review: no changes.

The exact committed archive was then characterized once. It returned:

```json
{"reason":"NONE","status":"CONFIRMED_DEFECT"}
```

The run was not retried. This documentation follow-up did not execute any test,
build, container, HTTP request, database command, or characterization runner.

## 9. Raw package, checksums, and cleanup

The ignored local raw package is identified by this repository-relative path:

`.evidence/raw/RCV2-FINISH-TRUST-001/20260901T211416Z-4ef77f8d`

Its checksum manifest binds:

| File | SHA-256 |
| --- | --- |
| `cleanup-receipt.json` | `d020557ecfcd8359e34a6d331f2b294c5fdd444e30a8b09b784c1e32d8d4ca50` |
| `provider-state.sqlite` | `ef7f584247b2e6686cb7fa28d1f04612d33e3ca918855d2dbe5ac1558c88b945` |
| `run-manifest.json` | `e79b6f679b320fdf2772a29cdcc49db093f24c12493b82ce8ae688a8a75a3a46` |

The cleanup receipt records status `CONFIRMED_DEFECT`, reason `NONE`, containers
removed `true`, and network removed `true`. The raw directory was finalized
read-only (`0555`) and its files read-only (`0444`). The run's secret and prohibited
value scans passed before this receipt was created.

## 10. Allowed claims and non-claims

Allowed claims:

- the exact local baseline reproduced the five missing invariants listed above;
- cross-owner mutation and request-derived owner reward application were observed
  with synthetic roles and small values;
- the second finish changed the run row without changing the first frozen AI input,
  job, or report;
- reward at-most-once and single job/report behavior were observed for this exact
  sequential scenario.

This receipt does not claim or perform:

- a production correction or security integration;
- a complete authorization, concurrency, or reward-abuse assessment;
- a reward cap, server reward formula, ledger, or terminal correction workflow;
- a schema, dependency, migration, API, fixture, or provider behavior change;
- a live-provider, real-account, physical-device, load, or production test;
- push, pull request, merge, deployment, or publication approval;
- resume, portfolio PDF, or employment-claim changes.

## 11. Correction options and recommended order

### A. Authenticated ownership predicate — P0, first

Derive user identity from an authenticated principal and make the finish update an
atomic owner-qualified operation, for example by requiring both session ID and
owner ID and rejecting a zero-row update. This closes the highest-impact trust
boundary. It requires coordinated authentication wiring and client-contract work.

### B. Server-authoritative reward — P0, second

Remove or ignore reward values from the finish DTO and calculate them from trusted
server state, preferably through an idempotent reward ledger. This eliminates direct
client control of balances but requires an explicit game-economy rule and migration
compatibility decision.

### C. Terminal transition and correction policy — P1, third

Use an atomic terminal state transition and reject later finish mutations with a
stable conflict response. If legitimate corrections are required, model them as an
explicit versioned workflow that also defines AI input/report replacement or
supersession. Simple rejection is smaller, but mobile retry compatibility must be
confirmed first.

No option was implemented in this baseline.

## 12. V2 return boundary and raw-retention risk

Wave 1A is complete when this sanitized receipt is committed and reported. Work may
then return to the existing V2 Wave 1 plan without merging a product correction from
this branch. The correction options remain separately scoped work with their own
acceptance criteria and regressions.

The machine-readable raw package is ignored by Git and resides in a temporary
isolated worktree. It is not durable evidence: removing the worktree or host cleanup
can destroy it even though this receipt and the recorded checksums remain in Git.
Before removing the worktree, the owner must separately decide whether to retain the
sanitized package in an approved restricted durable location or intentionally keep
only this checksum-bound receipt. This document authorizes neither publication nor
copying to an unreviewed destination.
