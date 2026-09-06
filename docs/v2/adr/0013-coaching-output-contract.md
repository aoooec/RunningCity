# ADR 0013: Provider-neutral coaching output contract

- Status: Accepted for `RCV2-31A`
- Decision: `PD-152` A/A/A/A approval
- Output kind: `RUN_COACHING_RESULT`
- Schema version: `1`

## Context

`RUN_COACHING_V1` freezes the trusted current source and the server-calculated
`RCV2-DISTANCE-ENVELOPE-001` bounds. A provider may phrase a report and select
one distance target, but it cannot choose a new metric, widen the bounds, or
invent a report-only reason. This decision defines only a provider-neutral
response contract and its fail-closed validation boundary.

The checked-in Draft 2020-12 schema is
[`run-coaching-output-001.schema.json`](../schemas/run-coaching-output-001.schema.json).
The executable valid branches are in
[`coaching-output-001.json`](../fixtures/coaching-output-001.json).

## Tagged union

Every response has `output_kind = RUN_COACHING_RESULT` and `schema_version =
1`. `result_kind` is the root discriminator. Top-level and nested objects use
exact key allowlists.

- `result_kind = PROPOSAL` requires `report` and exactly one `proposal`.
- `result_kind = REPORT_ONLY` requires `report` and forbids the `proposal` key
  entirely.

`report` has `text` and one or more unique `evidence_refs`. A proposal has
the exact `DISTANCE` / `GTE` / `METRES` triple, one integer `target_metres`,
one bounded `reason`, and one or more unique `evidence_refs`.

The only evidence references are `CURRENT_DISTANCE_OUTCOME`,
`TERMINAL_REFLECTION`, `PRIOR_DISTANCE_ANCHOR`, and
`PRIOR_MISSION_EVALUATION`. The anchor reference is available only when the
frozen input records `anchor.state = SELECTED`; the prior-mission reference is
available only when `prior_evaluation.state = EVALUATED`. Each evidence array
is validated independently against that input-specific set. There is no fixed
maximum below the number of available references, and content need not cite
every available reference.

`evidence_refs` identifies the main evidence on which the report or proposal
depends; it is not an exhaustive claim-by-claim citation list for every factual
phrase. REPORT_ONLY has no proposal object or proposal evidence array, so only
its report evidence is required. When a proposal exists, the report and
proposal each require their own independently valid nonempty evidence array.

The provider never emits a report-only reason. For a report-only input, the
server retains the frozen envelope's stable `no_proposal_reason`; it does not
accept a provider's substitute explanation as policy data.

## Validation boundary

Validation is intentionally layered:

1. an isolated strict Jackson parser accepts at most 8 KiB of raw UTF-8,
   rejects BOM, duplicate keys, trailing tokens, scalar coercion, fractional
   or scientific integers, and overflow, and never logs raw output;
2. the checked-in schema checks exact response shape, required keys, JSON
   types, enum values, and nonempty unique evidence arrays; and
3. a typed domain validator compares the parsed result with the frozen input:
   branch applicability, allowed evidence, exact metric/operator/unit, 100m
   grid, and inclusive lower/upper membership.

All failures return bounded stable `VALIDATION_*` codes. No candidate reaches
persistence after parser, schema, or domain failure. Text is trimmed and must
contain 1..400 Unicode code points for `report.text` or 1..160 for
`proposal.reason`; control characters are rejected. This contract does not
claim full natural-language medical or factual safety.

The accepted consumer-copy refinement is defined by
[ADR 0018](./0018-consumer-facing-coaching-copy.md). Current outputs also fail
closed when `report.text` or `proposal.reason` exposes the enumerated internal
or testing vocabulary.

The checked-in schema is a structural superset: it owns exact object keys,
required fields, JSON types, enum values, and collection shape. The strict raw
parser and frozen-input domain validator deliberately add transport lexical and
semantic constraints. In particular, text is trimmed before its Unicode
code-point limit is evaluated, so trim-aware text/reason length belongs to the
domain layer rather than JSON Schema's raw-string `minLength`/`maxLength`.

Draft 2020-12 `integer` describes the JSON numeric value, not its source
lexeme: a standard schema implementation can regard `5200`, `5200.0`, and
`5.2e3` as the same integer value. This contract separately requires the raw
parser to reject fractional and scientific lexical forms before schema/typed
shape validation. Fixtures name the expected layer: transport/parser or
schema-shape/domain.

## Consequences and non-goals

The schema fixture, typed result, parser, and validator are deterministic and
provider-neutral. They do not select a provider, construct a prompt, call a
provider, create jobs or attempts, persist reports or proposals, expose an
API, or change missions. Existing V1 report generation remains unchanged.
