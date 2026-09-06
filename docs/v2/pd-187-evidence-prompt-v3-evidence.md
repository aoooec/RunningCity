# PD-187 evidence-bounded prompt V3 evidence

## Outcome

The `OUTPUT_EVIDENCE` result from the approved 12-call probe exposed a contract
gap rather than a provider transport failure. The provider prompt said to use an
allowlist, while the server domain required every report and proposal evidence
array to contain one to three unique references that were actually available in
the frozen input.

Starting from clean evidence HEAD
`898c0ded68d54117e2462335779a9bad2a267271`, the current schema-2 projection now
uses `RUN_COACHING_PROMPT_V3`. It explicitly requires, independently for
`report.evidence_refs` and `proposal.evidence_refs`, one to three distinct values
selected only from the dynamic `available_evidence_refs`. A globally known enum
value remains forbidden when it is absent from that input-specific list.

Historical schema-1 projection and `RUN_COACHING_PROMPT_V1` bytes remain
unchanged. Historical schema-2/V2 audit rows remain accepted. V21 adds the new
schema-2/V3 audit pair without rewriting prior attempts. The exact outbound
bytes still produce the retained SHA-256 audit value; prompt and response bodies
remain unpersisted.

## Preserved boundaries

- The provider output schemas did not change. Their pinned SHA-256 values remain
  `6a77c6f5e61fd2b84c4b9076260cfc13b5fba7b2c4731e95a92aa3d98f31ecb6`
  for PROPOSAL and
  `f247a3a86a7445962e20897765ba58b14ee4fee9a43d67dd9ad0fec8d9c43631`
  for REPORT_ONLY.
- The compatibility subset still excludes `minItems`, `maxItems`,
  `uniqueItems`, and the other previously forbidden schema keywords.
- The strict parser, domain validator, output policy, target envelope/grid,
  production provider concurrency default 1, and Hikari default 10 are
  unchanged.
- Portfolio, resume, cover-letter, and GPS endpoint files are unchanged.

## Deterministic behavior verification

The local contract matrix exercises behavior rather than relying only on prompt
text assertions:

- one, two, and three distinct available references pass in REPORT_ONLY and
  PROPOSAL, including independent report and proposal arrays;
- zero, four, and duplicate references fail with
  `VALIDATION_OUTPUT_EVIDENCE` at the domain boundary for each applicable
  field;
- `PRIOR_DISTANCE_ANCHOR` and `PRIOR_MISSION_EVALUATION` fail when globally
  known but absent from the input-specific available list;
- both tagged branches, valid proposal target envelope/grid, and the unchanged
  strict provider schema subset are covered;
- a fake provider receiving the projected V3 prompt passes through strict
  parsing, domain validation, exact-byte audit, and structured result
  persistence;
- a negative fake provider uses an unavailable prior anchor and reaches
  `FAILED_FINAL`, `VALIDATION_DOMAIN`, A1 detail `OUTPUT_EVIDENCE`, and one safe
  WARN event without persisting a result.

Focused projection, matrix, gateway, model-port, and log-safety tests passed
20/20. The disposable PostgreSQL/PostGIS/Flyway contract passed 102/102 with V21
applied. The first two DB attempts exposed test-fixture assumptions—schema-1 was
correctly retaining V1, then a historical seed preceded the readiness activation
cutoff. The final fixture uses the real schema-2 mission-evaluation path and
passed without changing production behavior.

The full backend clean build discovered 329 tests: 221 executed and passed, 108
database-dependent tests were conditionally skipped, and there were zero
failures or errors. Production/local profile and sensitive-log safety tests
passed 8/8 within that run. The static AI recovery contract also passed.

## Proposed actual probe, not yet executed

The prompt behavior gate and concurrency comparison remain separate decisions
inside one bounded plan using fixed model `gpt-5.4-mini-2026-03-17`, synthetic
inputs, no retry, and a total hard cap of 12 provider calls:

1. Prompt reliability gate: four sequential calls at concurrency 1, covering
   two REPORT_ONLY and two PROPOSAL inputs with different dynamic evidence
   lists. All four must pass schema/domain validity, evidence cardinality,
   uniqueness, availability, branch correctness, and target envelope/grid.
2. Concurrency-2 comparison: only after the reliability gate passes, four calls
   at concurrency 2 with the same automatic checks.
3. Concurrency-4 comparison: only after the concurrency-2 stage passes, four
   calls at concurrency 4 with the same automatic checks.

Any validation detail, wrong branch or target, 429, 5xx, timeout, unexpected
error, or cost risk stops all later stages. All requests already admitted within
a concurrent stage may finish, but no replacement or retry is allowed. Evidence
retains only aggregate counts, safe codes/details, latency, token metadata, and
a checksum—never raw prompts, responses, credentials, or personal data.

This local work proves deterministic contract enforcement and fake-provider
integration. It does not yet prove that the fixed live model follows V3, that
concurrency above 1 is production-safe, or that Korean coaching prose meets a
human quality bar. Human prose review would require a separately approved
response disclosure and retention boundary.

## Commits and evidence

- implementation: `f116c80` (`feat(report): constrain coaching evidence prompt`)
- tests: `56a7bef` (`test(report): verify evidence prompt contract`)
- machine-readable summary:
  `docs/v2/fixtures/pd-187-evidence-prompt-v3-summary.json`

