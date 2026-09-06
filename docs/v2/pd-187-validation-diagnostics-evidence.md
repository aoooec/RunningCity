# PD-187 private validation diagnostics evidence

> Historical diagnostic record: the later fixed maximum of three evidence
> references was superseded by `RUN_COACHING_PROMPT_V4`; see
> `pd-187-evidence-prompt-v4-evidence.md`.

## Outcome

The prior actual-provider probe retained only `VALIDATION_DOMAIN`. That coarse
code proved that the response was safely rejected, but could not distinguish a
wrong result branch, invalid text, unusable evidence, a proposal constraint,
or target range/grid failure. Those cases imply different prompt, output
schema, or post-schema domain-contract corrections, so changing any contract
from the coarse code alone would have been guesswork.

The approved A1 implementation now preserves one allowlisted validation detail
from the strict parser or domain validator through the gateway, provider
failure, model failure, worker, and failed database attempt. The public
provider failure remains coarse, the job state and retry policy remain coarse,
and the public coaching status response remains exactly `status`,
`retryAllowed`, and `retryAvailableAt`.

No actual OpenAI call was made for this work.

## Durable detail boundary

Forward-only migration
`Backend/src/main/resources/db/migration/V20__coaching_provider_validation_detail.sql`
adds nullable `ai_generation_attempt.provider_validation_detail_code`. The
database check accepts only the fixed response and output-validation enum set,
requires a started provider call and final failed attempt, and binds each
detail to its permitted coarse error:

- response parser details map to `VALIDATION_SCHEMA`;
- `RESPONSE_BLANK` maps to `BLANK_RESPONSE`;
- output branch, text, evidence, proposal, target-range, and target-grid details
  map to `VALIDATION_DOMAIN`.

Existing attempts adopt the nullable column without rewrite or fabricated
detail. Normal successful attempts leave it null. `ai_generation_job` stores
only the existing coarse `last_error_code`; it does not duplicate the detail.

The detail contains no free text, target value, evidence content, user/session
identifier, HTTP status, header, exception message, prompt, response, or
credential. Failed raw model output is not persisted. Normal validated coaching
output continues to be stored exactly as before in
`run_coaching_generation_result`: report text, evidence references, proposal or
report-only reason, model, token counts, and latency. This change does not
create or remove normal-result persistence.

## Structured failure log

After one durable failure state transition, the worker emits one
`ai_job_attempt_failed` structured event. It contains internal job and attempt
IDs, attempt bounds, coarse error, nullable allowlisted detail, stable phase,
retry/final state, and whether the provider call started. Handled validation
and transient failures are WARN. An unexpected internal failure is sanitized
ERROR. A failed persistence operation emits the separate sanitized
`ai_job_attempt_persist_failed` ERROR event because no durable transition can
be claimed.

The events never attach the exception or cause and do not log user/session IDs,
raw prompt/response, provider body, headers, credential, or runner content.
The log is for operational search; the attempt column is the durable audit.
No external logging dependency or sink was added. High-cardinality WARN/ERROR
volume still needs a future metric and alert threshold decision; this change
does not infer one.

## Production-safe configuration

The sole base configuration previously enabled JPA SQL output, Hibernate SQL
formatting, Spring Web DEBUG, Redis DEBUG, and application DEBUG without a
production override. That was fail-open if deployment omitted a profile.

The base is now production-safe: SQL output and formatting are off and the
three logger groups are INFO. `application-local.yml` is activated only by the
explicit `local` profile and restores the previous development DEBUG and SQL
output. Database, Redis, provider, and JWT secret environment bindings remain
unchanged. Spring config-data tests verify both the default and explicitly
activated local behavior.

## Verification

- every existing strict parser/domain error maps to one allowlisted detail;
- Java and PostgreSQL reject coarse/detail mismatches and non-allowlisted text;
- a real database-backed domain failure stores `VALIDATION_DOMAIN` plus
  `TARGET_RANGE`, while normal success retains a null detail and its validated
  result;
- V20 applies on the clean migration chain and over a V19 database containing
  an existing attempt, preserving that attempt with null detail;
- public status DTO and controller expose no attempt detail or internal error;
- log capture verifies WARN/ERROR choice, phase, next state, provider-start
  flag, one-event behavior, no throwable, and prompt/response/credential/user/
  session canary non-exposure;
- base/local configuration and real Spring profile activation: PASS;
- isolated PostgreSQL AI recovery contract: PASS;
- full backend suite: 325 discovered, 217 executed, 108 conditional skips,
  0 failures, 0 errors.

## Actual reliability gate result

The user directly approved a bounded probe using fixed model
`gpt-5.4-mini-2026-03-17`, synthetic input, no retry, and a hard maximum of 12
calls. The concurrency-1 and concurrency-2 gates each produced four schema- and
domain-valid results. The concurrency-4 stage produced three valid results and
one `VALIDATION_DOMAIN` failure with allowlisted detail `OUTPUT_EVIDENCE`.

| Concurrency | Valid / calls | Elapsed | Throughput | Latency p50 / p95 |
|---:|---:|---:|---:|---:|
| 1 | 4 / 4 | 8.548 s | 0.468 req/s | 2.088 / 2.801 s |
| 2 | 4 / 4 | 3.572 s | 1.120 req/s | 1.720 / 1.852 s |
| 4 | 3 / 4 | 3.651 s | 0.822 valid req/s | 1.641 / 3.650 s |

All four concurrency-4 calls were already in that approved concurrent stage
when its failure was observed; there was no later stage or retry. Total provider
calls were exactly 12 and retry amplification was zero. There were no 429, 5xx,
timeout, or unexpected-error outcomes. The 11 successful results reported
7,604 tokens in aggregate. Usage for the validation-failed call was unavailable,
so that is a lower bound and no cost estimate is claimed.

The aggregate artifact and test result contain no credential, authorization,
raw-content canary, prompt, response, or personal data. Their post-run pattern
audit passed. The raw aggregate SHA-256 is
`633515b67e8410e9724519d78330c1f68264ac88bb8e1272ee43328b7d48be19`.

## Evidence-rule diagnosis and next decision

The new detail proves that the failure occurred in the evidence-reference
domain boundary. It does not reveal which evidence item or exact failed
subcondition, and no raw response is required or retained to establish the
contract gap:

- the prompt says to use allowlisted evidence but does not explicitly require
  each evidence array to contain one to three distinct values selected from
  `available_evidence_refs`;
- the provider schema restricts item values to the global enum but does not
  enforce cardinality, uniqueness, or per-input availability;
- the domain validator requires one to three unique references and rejects a
  prior anchor or evaluation reference when that fact is unavailable.

The provider-schema contract intentionally excludes `minItems`, `maxItems`, and
`uniqueItems`, so adding those keywords would change the approved strict schema
subset and can introduce provider compatibility risk. The smallest supported
correction is therefore a new prompt version that explicitly states the
existing evidence cardinality, uniqueness, and availability rules. That change
must be separately approved and verified with fake outputs before another
actual reliability probe. The current probe made no prompt or schema change.

Concurrency 2 showed promising latency and throughput in four calls, but the
sample is too small and concurrency 4 failed the response contract. Production
provider concurrency therefore remains 1. Hikari remains 10.

Compact evidence is stored at
`docs/v2/fixtures/pd-187-validation-diagnostics-summary-v1.json`. Portfolio,
resume, cover-letter, and the GPS intermediate endpoint were not changed.
