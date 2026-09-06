# PD-187 input-available evidence prompt V4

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

## Commits

- implementation: `bb73358` (`feat(report): align evidence refs with input availability`)
- tests: `70a0622` (`test(report): cover dynamic evidence selections`)
- machine-readable summary:
  `docs/v2/fixtures/pd-187-evidence-prompt-v4-summary.json`
