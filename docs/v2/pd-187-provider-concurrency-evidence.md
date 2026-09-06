# PD-187 bounded provider concurrency evidence

> Historical decision snapshot: the later approved default-2 decision and its
> regression evidence are recorded in
> `docs/v2/pd-187-provider-concurrency-default-2-evidence.md`. Measurements
> below remain historical evidence; statements that production remains at 1
> are superseded.

## Outcome

PD-187 implements the approved bounded-admission design while keeping the
production provider concurrency at 1. A deterministic fake-provider comparison
passed all concurrency 1, 2, and 4 scenarios. The separately approved actual
OpenAI probe stopped after its first four-request concurrency-1 stage because
one response failed the coaching domain constraint. No concurrency-2 or
concurrency-4 actual stage was attempted, so the actual comparison is
inconclusive and does not justify a production configuration change.

This document supersedes the unimplemented option analysis in
`docs/v2/pd-187-pool-contention-evidence.md`. It does not change that document's
historical observations.

## Implemented admission boundary

- The provider executor has `providerConcurrency` threads and a bounded queue
  of the same size. The default concurrency remains 1.
- A submitted task must start within the separately configured
  `providerQueueStartWait`, which defaults to 5 seconds.
- The provider response attempt has its own 100-second deadline. Configuration
  validation requires queue-start wait plus attempt deadline plus a 5-second
  result-recording margin to remain below the 120-second lease.
- The executor task first announces that it has started, then waits on a gate.
  The caller persists the provider-call audit marker while the lease and input
  identity are still valid, and only then opens the gate for the provider call.
- Queue saturation, queue-start timeout, executor shutdown, or audit failure
  cannot reach the provider. They retain provider-call count 0 and become the
  existing retryable infrastructure outcome.

The bounded queue fixes the prior zero-capacity handoff race without consuming
the provider response timeout while waiting for an executor thread. It does not
replace the durable database queue, lease, attempt, immutable-input, retry, or
result-uniqueness guards.

## Process-stop boundary

For configured concurrency `c`, at most `c` tasks can be waiting in the local
executor queue and at most another `c` can be running. Waiting tasks have not
passed the start gate, so they have neither a provider audit increment nor an
external call. A running task can be before the audit gate or already inside an
external call. After process loss, the durable lease-expiry recovery returns
eligible jobs to the database-backed retry flow.

The database prevents duplicate result persistence, but it cannot guarantee
exactly-once external invocation if the process dies after a provider accepted
a request and before the result is durably recorded. That ambiguity is an
explicit residual risk; increasing concurrency increases the maximum number of
simultaneously ambiguous in-flight calls.

## Deterministic comparison

The synthetic database-backed harness ran 60 jobs for each of six scenarios.
All 360 jobs succeeded with zero final failures, retryable attempts, duplicate
provider calls, connection timeouts, or deadlocks. Provider executor queue-start
wait p95 was 0 ms in every scenario.

When the fake provider's real capacity stayed at 1, configured concurrency
1/2/4 produced 6.20/6.85/6.15 jobs per second. Provider latency p95 grew from
110 ms to 211 ms and 426 ms because capacity wait, rather than useful provider
parallelism, grew to 104 ms and 320 ms. Configuring more threads than actual
provider capacity therefore provided no reliable throughput gain.

When fake provider capacity matched configured concurrency, throughput rose
from 6.02 to 9.26 and 12.51 jobs per second at concurrency 1/2/4. Provider
latency p95 stayed at 109–110 ms and database job queue-age p95 fell from 9.60
seconds to 6.35 and 4.73 seconds. These are local fake-provider diagnostics,
not OpenAI capacity claims.

The final isolated PostgreSQL pool rerun retained provider concurrency 1. It
completed 540/540 worker jobs and every finish probe through the 200-request
limit with zero worker failure, finish error, connection timeout, or deadlock.
Its worker throughput was 9.46 jobs per second with the deterministic 25 ms
provider.

## Actual OpenAI stop result

The user approved a hard maximum of 12 synthetic calls using fixed model
`gpt-5.4-mini-2026-03-17`, four calls at each concurrency 1, 2, and 4, with no
retry. The safety rule required all later calls to stop on a 429, unexpected
error, or cost risk.

Only the concurrency-1 stage ran. Of four calls, three produced schema-valid
and domain-valid coaching output and one produced the stable
`VALIDATION_DOMAIN` outcome. The harness therefore stopped after exactly four
provider calls. Retry amplification, 429, 5xx, and timeout counts were all
zero. The four-call latency was p50 2.160 seconds and p95 3.756 seconds; the
three successful calls completed at an aggregate 0.289 successful responses
per second over the stage.

Successful responses reported 1,428 input, 598 output, and 2,026 total tokens.
Usage for the failed domain-validation call was not available through the
failure result, so these figures are a lower bound and no cost estimate is
claimed. The aggregate artifact retains no raw prompt, raw response,
credential, authorization header, or personal data. A post-run pattern audit
also found no credential or authorization marker in the aggregate JSON or test
result XML.

The stopped probe is not evidence that concurrency 2 or 4 is unsafe; neither
stage ran. It is also not evidence that either setting improves real-provider
throughput. Production concurrency therefore remains 1 until a separately
approved probe can establish response-contract reliability and collect a
complete comparison.

## Verification and evidence

- bounded handoff, saturation, start-timeout, shutdown, audit-failure, deadline,
  configuration, and database audit tests: PASS;
- deterministic fake-provider concurrency comparison: PASS, artifact SHA-256
  `9bd7c1c02a28c3a8a18aa35cca47424de3d4ef6380dbb840eec486f38a1dacc7`;
- isolated PostgreSQL pool rerun: PASS, artifact SHA-256
  `3bdcc6b9b2337b624dfe074d7881c85149b5cca74631d2f4b587f3dd66cb5f30`;
- actual OpenAI probe: STOPPED after 4/12 calls by `VALIDATION_DOMAIN`, aggregate
  artifact SHA-256
  `5934bbc4334c5581f617cc608fab673827c60f57a957b2285c04ebe97bd9b43d`;
- final full backend suite: 314 discovered, 207 executed, 107
  environment-conditional skips, 0 failures, and 0 errors;
- compact aggregate evidence:
  `docs/v2/fixtures/pd-187-provider-concurrency-summary-v1.json`.

The live probe is disabled in normal test runs. Portfolio, resume, and
cover-letter artifacts were not changed.
