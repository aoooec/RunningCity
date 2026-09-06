# PD-187 input-available evidence prompt V4

> Subsequent decisions: 1A defines `evidence_refs` as primary supporting
> evidence rather than an exhaustive claim-by-claim citation list, and the
> production/default provider concurrency is now 2. The normative contract and
> current regression evidence are recorded in
> `docs/v2/adr/0013-coaching-output-contract.md` and
> `docs/v2/pd-187-provider-concurrency-default-2-evidence.md` respectively.

## Outcome

Starting from clean HEAD `cbae6aac2725985de81e93eacccbfcbaf487286b`,
the schema-2 projection now uses `RUN_COACHING_PROMPT_V4`. Each report and
proposal evidence array must be nonempty, unique, and a subset of the frozen
input-specific `available_evidence_refs`. The fixed maximum of three is removed:
all four currently defined references are valid when all four are available and
the specific text genuinely depends on each one. Availability does not require
selection, and report/proposal arrays are validated independently.

`CoachingEvidenceAvailability` is the single deterministic availability policy
used by both outbound projection and domain validation. It preserves all frozen
input facts while deriving, in stable order, current distance, terminal
reflection, selected prior distance anchor, and evaluated prior mission evidence.
Zero-length, duplicate, null, and unavailable/global-only selections still fail
as `VALIDATION_OUTPUT_EVIDENCE`.

V1, V2, and V3 prompt/audit pairs remain accepted. Flyway V22 adds V4 without
rewriting historical attempts. The provider-facing schemas were not changed;
their pinned SHA-256 values remain
`6a77c6f5e61fd2b84c4b9076260cfc13b5fba7b2c4731e95a92aa3d98f31ecb6`
for PROPOSAL and
`f247a3a86a7445962e20897765ba58b14ee4fee9a43d67dd9ad0fec8d9c43631`
for REPORT_ONLY.

## Verification

- Every nonempty unique subset for explicit availability sizes 1, 2, 3, and 4
  passes the shared policy.
- Four-reference REPORT_ONLY and four-reference report/proposal arrays in the
  PROPOSAL branch pass domain validation.
- Empty, duplicate, and input-unavailable/global-only references fail with
  `VALIDATION_OUTPUT_EVIDENCE`.
- Projection uses the exact shared deterministic allowlist for real inputs with
  two, three, and four available references.
- Prompt/audit compatibility covers V1, V2, V3, and V4; the disposable database
  applies V22 and verifies the resulting constraint.
- Focused output/projector/provider-schema tests passed 25/25.
- Disposable PostgreSQL/PostGIS/Flyway tests passed 103/103.
- Full backend clean build discovered 334 tests: 225 executed and passed, 109
  database-dependent tests conditionally skipped, with zero failures/errors.
- The AI recovery restart/timeout/retry scenarios passed at
  `.evidence/raw/RCV2-AI-RECOVERY-001/20260906T091100Z-cf446f5b`.

The first V4 implementation validation made no OpenAI call. A later separately
approved live-model gate at exact HEAD
`632737479ff40522689e31231fe6e4a4564d18db` stopped during its concurrency-1
stage because the temporary safe-summary harness raised a local
`NullPointerException` after the stage returned. The failure was in aggregate
serialization: a successful call has a null error code, and the harness passed
that null to an immutable set membership check.

The first planned REPORT_ONLY call is proven successful through schema, domain,
evidence, branch, exact-model, and bounded per-call token checks. It had all four
evidence references available, but the selected count and response text were not
retained. The sequential control flow proves between two and four provider calls
occurred; the exact count and later-call outcomes were lost before the summary
write, so they are not inferred. Retry count was zero and the 12-call hard cap
was not approached. Concurrency 2 and 4 were not started after the unexpected
local error.

The representative response write followed summary serialization, so no
REPORT_ONLY or PROPOSAL body was persisted and human semantic review could not
be completed. No prompt, provider response, envelope, credential, personal data,
or raw log was retained. The temporary harness was removed and no additional
OpenAI call was made. Details are in
`docs/v2/fixtures/pd-187-evidence-prompt-v4-live-gate-summary.json`.

Production concurrency, timeout/retry policy, Hikari setting, mission
transition, legacy report, activation path, portfolio, resume, and cover letter
remain unchanged.

## Approved V4 gate rerun

The user separately approved a rerun only after correcting and locally testing
the safe aggregation harness. At clean base `8462c1c`, the harness was split
into deterministic orchestration and an opt-in live adapter. It writes one
sanitized JSONL record immediately after each completed call; success records
with a null error code no longer enter a null-rejecting set membership check.
Four deterministic tests cover all-success, validation failure, transport
failure, and an unexpected mid-stage stop. They also prove that representative
text is excluded from incremental records. The full backend then discovered 339
tests: 229 executed and passed, 110 conditionally skipped, with zero failures or
errors.

The live rerun used exact execution HEAD
`c4344aac8eac36b9b6f6da67048e7aa3fe0fcaba`, fixed model
`gpt-5.4-mini-2026-03-17`, synthetic inputs, a new 12-call hard cap, and no
retry. All stages passed:

| Concurrency | Valid / calls | Elapsed | Latency p50 / p95 | Tokens |
|---:|---:|---:|---:|---:|
| 1 | 4 / 4 | 8.905 s | 1.949 / 2.897 s | 2,873 |
| 2 | 4 / 4 | 4.487 s | 2.046 / 2.435 s | 2,883 |
| 4 | 4 / 4 | 2.035 s | 1.635 / 2.033 s | 2,922 |

Across 12 calls, six were REPORT_ONLY and six were PROPOSAL. Schema, domain,
input-specific evidence subset/uniqueness, branch, and proposal target checks
all passed. There were zero validation failures, 429, 5xx, timeout, unexpected,
or cost-risk outcomes. Aggregate usage was 6,600 input, 2,078 output, and 8,678
total tokens; maximum per-call total was 847. Overall latency was 1.949-second
p50 and 2.897-second p95.

Four-reference selection was observed five times in REPORT_ONLY report arrays,
twice in PROPOSAL report arrays, and once in PROPOSAL proposal arrays. This
confirms that all-four selections pass when all four references are available,
without forcing every output to use all four.

Human review found the representative PROPOSAL fully consistent with supplied
facts, evidence, the 5,000..5,500m envelope and 100m grid, with no medical or
fabricated claim. The representative REPORT_ONLY text also matched all supplied
facts and the branch, with no medical or fabricated claim, but had one semantic
under-citation: it stated that current distance was missing without including
`CURRENT_DISTANCE_OUTCOME` in its three-reference array. This is not a current
schema/domain failure because the approved contract validates a nonempty unique
available subset; it remains a prompt-quality observation rather than a reason
to rewrite policy without a new decision.

The two representative bodies were displayed only in the authorized RunningCity
task and deleted immediately afterward. They are absent from repository,
evidence, and raw logs. The retained machine-readable aggregate is
`docs/v2/fixtures/pd-187-evidence-prompt-v4-live-gate-v2-summary.json`.

## Commits

- implementation: `bb73358` (`feat(report): align evidence refs with input availability`)
- tests: `70a0622` (`test(report): cover dynamic evidence selections`)
- live harness fix: `6832c35` (`fix(report): harden prompt v4 live gate audit`)
- live harness tests: `c4344aa` (`test(report): verify prompt v4 live gate stops safely`)
- machine-readable summary:
  `docs/v2/fixtures/pd-187-evidence-prompt-v4-summary.json`
