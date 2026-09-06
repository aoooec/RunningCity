# PD-187 pool contention and provider handoff evidence

> Historical load snapshot: these measurements used provider concurrency 1.
> The later approved production/default value of 2 and its bounded-admission
> regression evidence are recorded in
> `docs/v2/pd-187-provider-concurrency-default-2-evidence.md`. This notice does
> not reinterpret the measurements below.

## Assumptions and safety boundary

This evidence is a planning diagnostic for a small release, not a production
capacity certification. The planning model is DAU 100–300, about 30–70
concurrent runners, and a target envelope of 100 concurrent runners. A normal
near-finish group is modeled as 10–25 requests and a spike as 50–100. The
200-request stage is a conditional limit probe only. One hundred concurrent
runners are not assumed to produce one hundred simultaneous finishes.

All tests use isolated PostgreSQL, synthetic sessions, and a deterministic fake
provider. They make zero OpenAI calls, use no credential or Keychain, touch no
production traffic or user data, and do not alter production datasource
settings. Hikari's observed effective settings are `maximumPoolSize=10`,
`minimumIdle=10`, `connectionTimeout=30000ms`, `idleTimeout=600000ms`, and
`maxLifetime=1800000ms`; the repository contains no explicit override.

## Actual request and transaction shape

The phone requests high-accuracy locations every 3 seconds with a 5-metre
minimum movement. It flushes its upload buffer at 100 points or every 5 minutes,
but independently retains the complete `sessionArchive`. At finish,
`PhoneTerminalResultFactory` sorts that archive and sends every retained point
with a 1-based sequence. React forwards `RUNNING_TERMINAL_RESULT` to
`POST /sessions/{sessionId}/finish`.

The backend validates and canonicalizes the finish payload, finalizes the owned
session, batch-inserts GPS points, and, for two or more points, builds and
simplifies the PostGIS route inside the finish transaction. The load harness
uses the real controller and proxied transactional `RunService`; only the
post-finish reflection, distance-analysis, and generation callbacks are no-op
so that the measurement isolates the finish transaction and its shared pool.

Contract audit found one pre-existing mismatch outside this change: Android's
intermediate uploader targets `/api/v1/location/batch`, while the backend only
exposes a single, in-memory `/api/location` endpoint. The independent terminal
archive means final finish delivery is still intact, but intermediate durable
batch upload is not currently backed by a matching server contract. No fix was
made under this diagnostic approval.

## Test load

- warm-up: one excluded small request per pool;
- small payload: 0 GPS points at concurrency 5, 10, 20, and 40;
- realistic payload: 900 GPS points at 3-second spacing, representing 45
  minutes, at concurrency 10, 25, 50, and 100;
- conditional limit: 900 points at concurrency 200, run only after the
  100-request stage remained error-free;
- comparison: no AI worker versus a fresh 60-job database backlog and one
  worker for every stage;
- fake provider: 25 ms; production provider concurrency default: 1.

The harness records finish p50/p95/p99/max, success and error counts, connection
acquisition p50/p95/p99/max and timeouts, Hikari active/idle/pending/total, and
AI backlog outcomes. Run C and run D are retained as independent successful
repeats in
`docs/v2/fixtures/pd-187-pool-contention-summary-v1.json`.

## Observations

Both successful repeats completed every HTTP finish through the 200-request
limit with zero finish error, connection acquisition timeout, or deadlock. In
each worker scenario, all 540 jobs across nine fresh 60-job backlogs succeeded;
there were no final failures or retryable attempts. Aggregate fake-provider
throughput was 12.81 jobs/s in run C and 11.47 jobs/s in run D.

For the realistic 900-point request, Hikari pending demand began at concurrency
25: baseline/worker peaks were 15/16 in run C and 15/16 in run D. At 50 they
were 40/41, at 100 they were 89–90/91, and at 200 they were 187–188/190–191.
Connection acquisition p95 consequently rose from near zero at 10 to roughly
0.75–0.82 seconds at 25, 1.89–3.43 seconds at 50, 4.74–7.05 seconds at 100,
and 10.32–13.26 seconds at 200.

The worker's finish p95 effect is noisy at concurrency 10 and 100. Across both
repeats, it was consistently higher by about 11–15% at 25, 18–24% at 50, and
16% at the 200 limit. That is consistent with one worker adding at most one
active database connection while finish requests already saturate a ten-slot
pool. It does not justify a production pool-size change without a latency SLO
and tests on the intended host resources.

One earlier stress execution is intentionally excluded from latency aggregation:
its first worker-backed batch left all 60 jobs non-terminal after 30 seconds and
logged `WORKER_INVOCATION_FAILED`. The sanitized log did not retain the
throwable, so that observation alone cannot name the exception. It remains a
reliability signal and was not discarded as noise.

## Deterministic diagnosis

Problem: the configured provider executor is fixed-size, prestarts its core
threads, and uses a zero-capacity `SynchronousQueue` with `AbortPolicy`.
Continuous dispatcher submissions can arrive after a completed Future is
visible but before the provider thread has returned to its next queue `take`.

Hypothesis: this narrow handoff window rejects an otherwise valid next job even
with dispatcher concurrency equal to provider concurrency.

Reproduction: a test-only executor blocks the sole provider thread in
`afterExecute` after the first Future completes. The second worker call then
submits while no consumer is waiting, and rejection is deterministic. Once the
thread reaches its next `take`, a third call succeeds.

Confirmed effects:

- the rejected job becomes `FAILED_RETRYABLE` with
  `INFRASTRUCTURE_TEMPORARY` and `nextAttemptAt = now + 30s`;
- actual provider invocations remain zero for the rejected database-backed
  attempt;
- `provider_call_count` nevertheless increments to one because
  `markProviderCallStarted` runs before executor acceptance;
- the dispatcher does not hot-loop a future-due retry and leaves it for the
  recovery wake;
- for this deterministic cause, database claiming, lease expiry, and provider
  response failure are excluded.

The deterministic test establishes a real provider-executor handoff boundary.
It does not retroactively prove that the earlier sanitized stress-run log came
from the same exception.

## Small-release judgement

The current ten-connection pool completed the target and limit probes without
errors under this isolated test, but it was saturated from 25 realistic
simultaneous finishes and accumulated multi-second connection wait by 50–100.
Therefore 10 is a reasonable normal near-finish probe, 25 is already the
saturation edge, 50–100 is a stress envelope, and 200 is only headroom evidence.
"Safe for 100" cannot be claimed until a product finish-latency SLO and
host-resource measurements exist.

The 25 ms fake provider isolates scheduling and pool contention; it is not an
OpenAI latency model. Two earlier real-API observations averaged about 2.97
seconds and are insufficient to set an SLO. With one provider call at a time,
100 queued jobs take about 5 minutes at 3 seconds each or 25 minutes at 15
seconds each, before retry effects.

## Next choices

No production correction is included in this evidence commit. A new technical
decision is required:

1. **A — recommended:** replace the zero-capacity handoff with a bounded
   provider executor queue sized to configured concurrency, add a separately
   configurable queue-admission/wait budget, retain the provider response
   deadline, require total wait plus attempt to stay within the lease, and move
   provider-call-start audit mutation until the task is accepted or starts.
2. **B:** retain `SynchronousQueue`, but retry admission deterministically until
   a short, separately configured admission deadline; mark provider-call-start
   only after acceptance. This keeps zero buffering but increases coordination
   complexity.
3. **C:** keep the current behavior and rely on retry plus the 30-second recovery
   wake. This preserves code but permits avoidable delayed jobs and audit
   overcount, so it is not recommended.

Whichever correction is selected should rerun the deterministic handoff test,
isolated database contract suite, and the pool-contention comparison before any
production setting is changed.

## Reproduction and verification

- `python3 tools/pd187_resilience_load.py --suite pool --output-dir <dir>`
  recreates the isolated pool diagnostic and emits a sanitized JSON result;
- `python3 tools/ai_recovery_db_contract.py` verifies migrations and real
  database job/attempt transitions;
- focused handoff, dispatcher, and database tests cover the deterministic
  rejection, bounded recovery scheduling, and audit outcome.

Observed final verification on this branch:

- full backend Gradle suite: 305 discovered, 201 executed, 104
  environment-conditional skips, 0 failures, 0 errors;
- isolated PostgreSQL migration and AI recovery database contract: PASS;
- summary JSON parse and repository whitespace/error check: PASS;
- successful run D raw-result SHA-256:
  `f1df6777eddba950ccb8636c3f0f8d8974bae87f7dd17877a0de3456601efca8`.

This evidence changes only tests, diagnostic tooling, and documentation after
the accepted production implementation commits. Portfolio, resume, and
cover-letter artifacts remain untouched.
