# PD-187 provider concurrency default 2 decision evidence

## Decision and lineage

At exact clean base `21f86f1`, the approved production/default coaching
provider concurrency changed from 1 to 2. The environment override remains
`RUNNINGCITY_COACHING_WORKER_PROVIDER_CONCURRENCY`; an override of 4 was bound
through Spring's environment-property path and verified in the runtime wiring.
No datasource, retry, timeout, lease, model, prompt, or API credential setting
changed.

Earlier PD-187 evidence that records a production default of 1 remains a
historical snapshot of the decision at that time. This document supersedes
only that default-setting conclusion, not the measurements or safety findings
in those artifacts.

## Preserved admission and recovery boundaries

- Provider-call threads and dispatcher worker threads both equal configured
  concurrency.
- The provider executor queue remains an `ArrayBlockingQueue` whose capacity
  also equals configured concurrency. Saturation still rejects admission
  instead of allowing an unbounded in-process backlog.
- Queue-start wait remains 5 seconds, provider attempt deadline remains 100
  seconds, and the lease remains 120 seconds. Validation still requires
  queue-start wait plus attempt deadline plus a 5-second recording margin to
  fit strictly inside the lease.
- Provider concurrency is still validated within 1..16. A drain cycle remains
  bounded by 32 jobs and 5 seconds, with the durable database queue as source
  of truth and the 30-second scheduler retained for missed-wake, restart,
  retry-due, and expired-lease recovery.
- Retry remains capped at three attempts with 30-second and 2-minute backoff.
  Admission failure before provider start remains retryable without recording
  or issuing a provider call.
- Existing output-size, schema/domain, prompt/model, token-usage audit, and
  fail-closed transport protections remain unchanged. This decision performed
  no OpenAI call and introduced no retry amplification or new cost surface
  beyond the approved increase to two admitted provider calls.

With concurrency 2, the local executor can have at most two running and two
queued tasks. Queued tasks have not crossed the provider-call audit gate. The
known process-loss ambiguity is therefore bounded to at most two external
calls already in flight; durable result uniqueness and lease recovery remain
unchanged.

## 1A evidence meaning

`evidence_refs` means the main evidence on which a report or proposal depends.
It is not an exhaustive claim-by-claim citation list for every factual phrase.
Availability permits selection but does not require every available reference
to be selected. Each emitted array must still be nonempty, unique, and a subset
of the immutable input's available references.

REPORT_ONLY has only its report evidence array. PROPOSAL requires independently
valid, nonempty report and proposal evidence arrays. This accepted meaning is
normative in `docs/v2/adr/0013-coaching-output-contract.md` and resolves the V4
representative REPORT_ONLY under-citation observation as contract-compliant,
while retaining it as a prompt-quality observation.

## Verification

- Runtime configuration tests verified default 2, the environment override to
  4, provider executor core/max size, equal bounded queue capacity, dispatcher
  worker sizing, timeout/lease ordering, and fail-closed transport cardinality.
- Focused dispatch, bounded handoff/backpressure, retry, and timeout tests
  passed. Single-worker drain-cycle tests now set concurrency 1 explicitly so
  they test their intended contract independently of the production default.
- A deterministic fake-provider backlog completed 60/60 jobs at default
  concurrency 2 in 983 ms and at configured concurrency 4 in 494 ms; the
  three-job default sentinel completed in 63 ms. External API calls were zero.
  These local timings are regression diagnostics, not production throughput
  or OpenAI capacity claims.
- The full backend clean build discovered 339 tests: 229 executed and passed,
  110 environment-conditional tests skipped, with zero failures or errors.
- The disposable PostgreSQL/PostGIS/Flyway database contract passed 103/103,
  covering durable retry, lease, immutable-input, and duplicate-result guards.
- No actual OpenAI call was made. No prompt, response, provider envelope,
  credential, personal data, or raw log was retained as evidence.

## Commits and compact evidence

- default and wiring tests: `21cf696`
- 1A contract documentation: `b1a3240`
- explicit single-worker drain fixtures: `75d9fcf`
- compact aggregate:
  `docs/v2/fixtures/pd-187-provider-concurrency-default-2-summary.json`

Portfolio, resume, and cover-letter artifacts were not changed.
