# PD-187 worker dispatch evidence

> Historical implementation snapshot: provider concurrency was 1 when this
> evidence was captured. The later approved default of 2 is recorded in
> `docs/v2/pd-187-provider-concurrency-default-2-evidence.md`; all other
> dispatch and recovery conclusions below remain in force.

## Scope and safety boundary

The implementation starts from clean base `dc39ce2` on
`codex/pd187-worker-dispatch`. It preserves the database-backed job state,
claim, lease, retry, immutable-input, and uniqueness guards. All load probes
use deterministic synthetic jobs and a local fake provider. External API calls,
OpenAI credentials, Keychain, production traffic, and real user data are zero.

Production defaults remain conservative:

- provider concurrency: 1;
- jobs per drain cycle: 32;
- drain time budget: 5 seconds;
- fallback recovery poll: 30 seconds.

## Before and after

The accepted pre-change evidence is retained at commit `eebc309`. It showed
that the old runtime completed one job per fixed-delay poll. A three-job,
25-millisecond fake-provider sentinel took about 60.2 seconds because it waited
twice for the default 30-second delay. A separate 60-job application burst with
a scaled 300-millisecond poll measured queue-wait p95 of 19.742 seconds.

The post-change local probe in
`Backend/src/test/java/com/runningcity/report/coaching/config/Pd187WorkerDispatchLoadTest.java`
measured:

| Scenario | Jobs | Fake provider delay | Elapsed |
|---|---:|---:|---:|
| Default concurrency 1 sentinel | 3 | 25 ms/job | 120 ms |
| Default concurrency 1 backlog | 60 | 25 ms/job | 1,896 ms |
| Configured concurrency 4 proof | 60 | 25 ms/job | 500 ms |

The concurrency-4 result proves configurability; it is not a recommendation to
change the production default. The probes have different diagnostic layers, so
the 60-job figures are not presented as an end-to-end production throughput
benchmark. The like-for-like scheduler conclusion is that the post-change
three-job sentinel does not incur either 30-second inter-job delay.

## Implemented guards

- Job creation publishes an advisory event inside its transaction. A
  transaction listener wakes the dispatcher only after commit; rollback does
  not wake it.
- A coalescing asynchronous dispatcher drains the durable queue continuously,
  but bounds each cycle by job count and elapsed-time budget. Reaching a bound
  schedules another immediate cycle.
- The 30-second scheduler only wakes the same dispatcher, retaining missed-wake,
  retry-due, lease-expiry, and restart recovery.
- Provider concurrency sizes both dispatcher workers and a prestarted,
  zero-queue provider executor. Local backlog remains in the database rather
  than consuming the provider response deadline.
- Readiness reconciliation rotates missing reflection waits, due reflection
  timeouts, and ready-source activation within a bounded batch. Input recovery
  also processes a bounded batch and stops on an incomplete head to avoid a hot
  loop.

## Verification

- focused dispatcher, transaction-event, configuration, fairness, deadline,
  and recovery tests: PASS;
- full backend Gradle test suite: PASS;
- isolated PostgreSQL migration and database contract suite: PASS;
- whitespace/error check: PASS.

Implementation commits are `5672ba0` (after-commit bounded dispatch) and
`5df76ce` (fair bounded reconciliation). Portfolio, resume, and cover-letter
documents were not changed.
