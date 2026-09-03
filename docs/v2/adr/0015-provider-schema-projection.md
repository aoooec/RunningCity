# ADR 0015: Branch-specific provider schema projection

- Status: Accepted for the common `RCV2-20` spike contract
- Decision: `PD-155`, A/A/A/A

## Context

The provider-neutral `RUN_COACHING_RESULT v1` contract is a strict root
`oneOf` union between `PROPOSAL` and `REPORT_ONLY`. OpenAI Structured
Outputs requires a root object, every object property to be required, and
`additionalProperties: false`. It supports only a subset of JSON Schema, so
the common root union and server-owned domain restrictions cannot be submitted
unchanged as a strict provider schema.

The frozen input already determines whether a distance envelope exists.
Changing the common contract to a nullable object would reintroduce invalid
branch states to accommodate a provider limitation.

## Decision

The adapter selects exactly one root-object provider schema from the frozen
input:

- `ENVELOPE` selects `run_coaching_proposal_v1`;
- `REPORT_ONLY` selects `run_coaching_report_only_v1`.

Both schemas use singleton enums instead of `const`, require every declared
property, and close every object with `additionalProperties: false`. They do
not use a root union, numeric bounds, text or array size limits, array
uniqueness, patterns, or other keywords outside the provider strict subset.

Provider validation is an early shape constraint, not the source of truth.
Every returned UTF-8 payload must still pass
`StrictCoachingOutputParser` and `CoachingOutputDomainValidator`. The
server-owned validator remains responsible for branch membership, distance
bounds, 100-metre grid, evidence availability and uniqueness, and text rules.

## Boundary

The common spike contract owns only provider-neutral schema selection,
transport input/output types, normalized metadata, and the mandatory
post-provider validation gateway. It does not select a framework, change the
current V1 worker/job/database/persistence path, schedule retries, or make a
network call.

Spring AI and the official Java SDK must implement the same transport SPI in
isolated candidate branches. A candidate cannot be accepted if output bypasses
the common gateway, a logical invocation performs more than one outbound
request, or a prompt, frozen payload, raw response, API key, or stable
user/session identifier appears in an exception or log.

Official constraint reference:
https://developers.openai.com/api/docs/guides/structured-outputs
