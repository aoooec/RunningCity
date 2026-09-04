# RCV2-32B/C disabled coaching execution manifest

## Status and activation

This manifest defines the disabled end-to-end execution slice from frozen
`RUN_COACHING_V1` input through a validated structured result. The selector is
default **OFF**: no controller, finish hook, scheduler, or legacy-report path
creates or executes a coaching job until a separate cutover decision.

## Durable contract

- Existing `ai_generation_input` rows of kind `RUN_COACHING_V1` are immutable
  input identities. A pending job is created only for that kind and uses the
  same input row in the same transaction.
- `(session_id, job_type)` and `input_id` remain the idempotency keys. A
  concurrent loser may reuse only the identical coaching job; it never mutates
  the input or winner.
- `RUN_COACHING_V1` uses a new `RUN_COACHING_V1` job type. Legacy
  `RUN_REPORT_COMPAT` creation, claiming, retry, and report persistence retain
  their existing behavior.
- A successful coaching attempt atomically stores exactly one structured,
  server-validated result bound to its job and input, then marks the attempt and
  job `SUCCEEDED`. It never writes `run_ai_report`.
- A provider failure is mapped only through the accepted provider taxonomy:
  timeout/connection/408/429/500/502/503/504 are retryable through the existing
  worker-owned bounded backoff; all other codes are final. Retry-After is never
  scheduled or persisted.

## Routing and privacy

The type-aware worker routes `RUN_COACHING_V1` to the selected Spring gateway.
The gateway owns strict provider-schema selection and the existing parser and
domain validator. Stored results contain the validated structured value and
neutral metadata only; prompts, canonical payloads, raw provider bodies,
credentials, and provider request IDs are neither logged nor persisted.

## Schema and commit boundaries

1. This manifest and an expand-only migration add the coaching job type and
   result relation; no legacy constraint is weakened.
2. Creation and typed dispatch add no activation hook.
3. Result completion changes only the coaching branch; it keeps the legacy
   report completion SQL untouched.
4. Tests cover transaction/idempotency, typed fake routing, stable retry/final
   mapping, stale lease/concurrency, and legacy isolation. Full Backend and
   Python regression are the final gate.

## Exclusions

No owner API, result presentation, proposal/mission activation, selector
cutover, live provider/key, deployment, merge, or dirty-worktree reconciliation
is part of this work item.
