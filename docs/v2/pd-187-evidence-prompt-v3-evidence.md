# PD-187 evidence-bounded prompt V3 evidence

> Historical record: V3's fixed maximum of three references was superseded by
> `RUN_COACHING_PROMPT_V4`; see `pd-187-evidence-prompt-v4-evidence.md`.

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

## Actual prompt reliability gate

The user approved the bounded plan at exact clean HEAD
`4228f1c425119c725a2972e7be7958cc0ba7d588`, fixed model
`gpt-5.4-mini-2026-03-17`, synthetic inputs only, no retries, and a total hard
cap of 12 provider calls. The sequential concurrency-1 gate ordered two
REPORT_ONLY cases before two PROPOSAL cases.

The first REPORT_ONLY case passed strict schema, domain, evidence, and branch
validation. The second REPORT_ONLY case failed with `VALIDATION_DOMAIN` and
allowlisted detail `OUTPUT_EVIDENCE`. The gate stopped immediately after two
provider calls. Neither PROPOSAL case nor the concurrency-2 or concurrency-4
comparison ran. Retry amplification was zero.

The observed concurrency-1 aggregate was one success and one failure over
4.542 seconds, with 2.062-second p50 and 2.477-second p95 latency. Safe metadata
from the successful call reported 431 input, 77 output, and 508 total tokens.
Failed-call usage was unavailable, so these values are lower bounds and no cost
estimate is claimed. There were no observed 429, 5xx, timeout, unexpected-error,
model-mismatch, or cost-risk outcomes before the required stop.

The failed case exposed all four globally valid evidence references as actually
available. Because duplicate or unknown enum values fail earlier at the strict
schema boundary, this `OUTPUT_EVIDENCE` result narrows the remaining cause to
cardinality: the report evidence array contained either zero or four values.
The privacy boundary intentionally does not distinguish which. V3 therefore did
not establish reliable live-model compliance when four evidence choices are
available, even though the local deterministic and fake-provider contracts pass.

One validated REPORT_ONLY response was displayed only in the authorized
RunningCity task for human inspection. No PROPOSAL call completed, so no honest
PROPOSAL representative existed to display. No response body, provider envelope,
prompt, credential, or personal data was written to the repository, logs, or
evidence. The temporary standalone harness retained no generated response and
was removed after execution.

Production provider concurrency remains 1 and Hikari remains 10. A new prompt
change or another actual call requires a separate decision; this run does not
support raising production concurrency.

## Commits and evidence

- implementation: `f116c80` (`feat(report): constrain coaching evidence prompt`)
- tests: `56a7bef` (`test(report): verify evidence prompt contract`)
- machine-readable summary:
  `docs/v2/fixtures/pd-187-evidence-prompt-v3-summary.json`
