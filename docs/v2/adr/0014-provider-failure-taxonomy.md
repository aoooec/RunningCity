# ADR 0014: Provider-neutral failure taxonomy

- Status: Accepted for `RCV2-24A`
- Decision: `PD-155`, A/A/A/A

## Context

The recovery worker owns durable attempts and retry scheduling. Provider
libraries must not decide retries, expose raw response details, or change a
job after a worker timeout. This decision adds a pure, provider-neutral failure
taxonomy for future adapters; it does not change the current V1 worker,
database, job states, persistence, provider selection, or network behavior.

The executable matrix is
[`provider-failure-001.json`](../fixtures/provider-failure-001.json).

## Stable classification

Only these candidates are retryable:

- `TRANSPORT_TIMEOUT`;
- `TRANSPORT_CONNECTION`;
- HTTP `408`, `429`, `500`, `502`, `503`, and `504`.

All other classifications are final/non-retryable: `AUTH`,
`REQUEST_REJECTED` (HTTP `400` or `422`), HTTP `409`, HTTP `501`, HTTP `505`, `REFUSAL`,
`INCOMPLETE`, `CONTENT_MISSING`, `RESPONSE_SHAPE`, `VALIDATION_SCHEMA`,
`VALIDATION_DOMAIN`, `ADAPTER_INTERNAL`, and `UNKNOWN`.

An absent status or an unrecognized status never becomes retryable by
inference. HTTP `408` and `409` are explicitly represented instead of being
folded into broad client-error handling. The bounded 5xx allowlist avoids
treating unsupported server statuses as transient.

## Retry-After observation

The value object retains only one of:

- `UNAVAILABLE` for an absent/blank header;
- `AVAILABLE_BOUNDED` with a non-negative delta-second value from `0..3600`;
- `AVAILABLE_UNUSABLE` for a present but non-parseable, negative, or out-of-
  bound value.

Raw header text is consumed only by the pure normalizer and is never retained,
logged, persisted, or used to sleep or change `next_attempt_at`. The existing
worker-owned backoff remains the only scheduling authority.

## Boundary

Future Spring AI and official SDK adapters map their framework-specific errors
to this contract, then use the same output parser and domain validator. One
logical worker attempt observes one outbound call; library retries and response
self-repair must be disabled and tested separately with fake HTTP fixtures.

No prompt, frozen input, raw response/error body, API key, provider request ID,
or stable user/session identifier may occur in `ProviderFailure`, its exception
message, or logs. This taxonomy does not claim that a provider request was
remote-side idempotent or that cancellation stops an already-observed request.
