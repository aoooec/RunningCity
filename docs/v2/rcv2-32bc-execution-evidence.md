# RCV2-32B/C execution evidence

## Outcome

The original RCV2-32B objective was a disabled, typed coaching-generation path over
the immutable `RUN_COACHING_V1` input. 32B alone was insufficient because a
provider response could not yet be retained as a structured, atomically completed
result. PD-164 selected C: structured result persistence. PD-165 selected A: a
minimal, deterministic provider-request projection.

This evidence covers the resulting disabled end-to-end primitive. It does not
activate a production feature.

## Decision and privacy boundaries

- Input and pending coaching job are created atomically from a frozen source set.
- A typed claim is routed through a default-OFF router. Job type and input kind
  mismatches fail before a provider call.
- One prepared call supplies both the provider bytes and the attempt audit trace.
  The retained trace is schema version, prompt version, and SHA-256 only; request
  and response bodies are neither retained nor logged.
- PD-165 A forwards only the Korean contract, proposal/report-only branch,
  permitted distance/reflection/anchor/envelope/evidence facts. It excludes
  owner/session/source identities, timestamps, hashes, route/GPS, heart-rate,
  cadence, reflection note, profile, and credentials.
- Validated coaching output is persisted atomically in the coaching result
  relation. The legacy report relation remains untouched for coaching jobs.

## Git evidence

- Exact base: `1618153501082b4f1c2e1756ddb0bd8955058d3a`
- Final implementation: `9f3c24413f3a2be405291356f9213d9d7e28e224`
- Final tree: `c7f1d89eca26ac24b43047550ef2b9a6b60893f8`

Semantic implementation commits, oldest first:

- `3736366`, `c3cb97b`, `4edc703`, `cc53e0d`, `e0a4a70`, `3abf206`,
  `11adf85`, `c8c1800`, `3737309`, `c38d717`, `eb0dd70`, `815eb42`,
  `4e84cdf`, `55b54b1`, `1a569f5`, `9f3c244`.

The first retained-result DB run at `c38d717` exposed a teardown FK failure
(70 of 71 tests completed). `eb0dd70` corrected fixture cleanup without relaxing
the FK policy. Later corrections added the durable audit trace, single prepared
request boundary, concrete canonical resolver, connected DB path, concurrent
creation, retryable/final/stale failure matrix, and exact-byte audit assertion.

## Validation evidence

Final commands:

- `bash Backend/gradlew -p Backend clean build --rerun-tasks`
- `python3 tools/v2_ai_recovery_contract.py`
- `python3 tools/ai_recovery_db_contract.py`

Observed final aggregates:

- Gradle: 221 total; 149 executed pass; 72 DB-dependent skipped; zero failures
  and zero errors.
- Python recovery contract: 76 of 76 pass.
- Isolated PostgreSQL/Flyway contract: 76 of 76 pass; zero failures, errors, or
  skipped tests.

Directly proven: connected frozen-input creation through worker/router/concrete
resolver/fake gateway/structured persistence; one result and zero legacy report;
exact outbound-byte digest audit; concurrent creation convergence; missing-audit
and type-mismatch fail-closed behavior; retryable HTTP 429, final validation
failure, and stale-completion recovery.

Inferred rather than production-proven: live provider behavior and operational
throughput, because no live provider call or deployment was made.

## Deliberate exclusions

Selector/configuration/production bean/controller/scheduler/live provider wiring
remain OFF. No owner API, UI, mission or decision-flow change, API cutover,
production activation, canary, deployment, or credentials were included.

## Portfolio-safe claim

Built and contract-tested a disabled, privacy-bounded coaching-generation
execution primitive with immutable inputs, typed routing, exact-byte audit
metadata, structured atomic persistence, and direct retry/failure/stale-lease
regressions. It is intentionally not a deployed coaching feature.
