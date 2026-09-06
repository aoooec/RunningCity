# ADR 0018: Consumer-facing coaching copy

- Status: Accepted correction
- Prompt version: `RUN_COACHING_PROMPT_V5`
- Provider request schema: `2` (unchanged)
- Output schema: `1` (unchanged)

## Context

The V4 evidence rules correctly constrained output shape and evidence selection,
but they did not distinguish internal control language from copy shown to a
runner. A deterministic fixture consequently exposed terms describing tests,
validation, and server-calculated bounds in product screenshots. The target
range was still safe, but its implementation mechanics were not suitable UI
copy.

## Decision

V5 retains all V4 evidence, branch, range, grid, non-medical, and no-invented-fact
instructions. It adds a consumer-copy rule for `report.text` and
`proposal.reason`:

- write concise, supportive, factual Korean addressed directly to a runner;
- describe a proposal as an AI suggestion based on the current run and only
  eligible prior running records that are actually supplied;
- when no prior record is supplied, refer only to the current run;
- do not expose bounds, grid, validation, implementation, or testing mechanics;
- do not use the enumerated internal vocabulary, including `서버`, `허용 범위`,
  `하한`, `검증용`, `결정론적`, `스키마`, `schema`, `evidence`, `ref`,
  `allowlist`, `server`, `deterministic`, and `test` variants.

The domain validator independently rejects that vocabulary with
`VALIDATION_OUTPUT_TEXT`. This is a fail-closed product-copy boundary; prompt
compliance alone is not trusted.

The database audit constraint accepts the historical V1–V4 prompt versions and
the current V5 version. Existing attempt records remain valid. No provider,
model, timeout, retry, evidence meaning, target envelope, or persistence rule
changes.

## Deterministic evidence copy

The fake provider follows the same truth boundary:

- without eligible prior records, it refers only to the current run;
- with eligible prior evidence, it may refer to the current and recent records;
- proposal copy identifies the target as an AI suggestion without describing
  range mechanics.

No actual OpenAI call is authorized or performed by this correction. A future
V5 live probe requires a separate explicit approval.
