# ADR 0011: Distance-only coaching envelope policy

- Status: Accepted for `RCV2-30B`
- Decision: `PD-145`
- Policy version: `RCV2-DISTANCE-ENVELOPE-001`
- Scope: pure first-slice distance target bounds

## Context

The coaching provider must not choose an unrestricted running target. Before a
future provider request is built, RunningCity computes an inclusive,
server-owned distance range from immutable source facts. The range is a
conservative product progression contract, not a medical safety threshold or
an injury-prevention guarantee.

The first slice uses only a route-derived whole-metre distance, the terminal
reflection decision, and an optional prior-30-day maximum eligible distance.
Heart rate, pace, fitness level, profile goal, reflection note, AI proposals,
and provider output cannot widen or otherwise influence this envelope.

The fixed policy fixture is
[`distance-envelope-001.json`](../fixtures/distance-envelope-001.json). It is
an executable contract, not illustrative documentation.

## Decision

### Pure inputs

The calculator accepts only:

- distance outcome `AVAILABLE`, `MISSING`, or `INVALID`;
- for `AVAILABLE`, the current immutable route-derived distance as a signed
  `long` count of whole metres;
- terminal reflection `SUBMITTED`, `SKIPPED_BY_USER`, or `TIMED_OUT`;
- for `SUBMITTED`, perceived effort `1..5` and satisfaction `1..3` from the
  exact terminal reflection version;
- an optional prior-30-day maximum eligible distance in whole metres.

The calculator reads no database, repository, clock, locale, timezone,
provider, or application service.

### Future anchor selector

`RCV2-32A`, not this calculator, will select and freeze the optional anchor.
For the same owner it considers the half-open interval
`[current run start - 30 days, current run start)`, filters by the same
`NORMAL + PHONE + CREATE_THEN_FINISH` eligibility and `AVAILABLE` distance
contract, and selects the maximum distance. A distance tie is resolved by run
start descending and session ID descending. The current run, an AI proposal,
and the profile goal are excluded.

### Units, grid, and domain

- calculation unit: whole metres in signed `long` values;
- target grid: `100m`;
- raw current-distance product domain: inclusive `1,000m..40,000m`;
- baseline: `floorTo100(current)`;
- upper bounds are rounded down to the grid;
- lower bounds are rounded up to the grid;
- arithmetic is checked and never wraps around.

An out-of-domain raw current value is report-only. Rounding cannot make it
appear valid.

### Reflection direction

- effort `1`/`2` means `VERY_EASY`/`EASY`, `3` means `MODERATE`, and
  `4`/`5` means `HARD`/`VERY_HARD`;
- satisfaction `1`/`2`/`3` means
  `DISSATISFIED`/`NEUTRAL`/`SATISFIED`;
- `INCREASE_ALLOWED` requires effort `1..2` **and** satisfaction `3`;
- `REDUCE_OR_MAINTAIN` wins if effort is `4..5` **or** satisfaction is `1`;
- every other submitted combination is `MAINTAIN_ONLY`;
- skip and timeout are always `MAINTAIN_ONLY`.

The reduce rule deliberately wins mixed signals such as easy+dissatisfied and
hard+satisfied.

### Exact formulas

For `INCREASE_ALLOWED`, a missing anchor narrows the result to the baseline.
With an anchor:

```text
upper = floorTo100(min(
  floor(current * 110 / 100),
  current + 1,000,
  floor(prior_30d_max * 110 / 100),
  40,000
))
```

The inclusive range is `[baseline, upper]`. If `upper < baseline`, it narrows
to `[baseline, baseline]`.

`MAINTAIN_ONLY` is `[baseline, baseline]`.

For `REDUCE_OR_MAINTAIN`:

```text
lower = ceilTo100(max(
  ceil(current * 90 / 100),
  current - 1,000,
  1,000
))
upper = baseline
```

If rounded `lower > upper`, the result narrows to the baseline.

### Result and failure boundary

Every result carries the policy version, decision kind, direction, metric
`DISTANCE`, unit `METRES`, operator `GTE`, `100m` grid, nullable inclusive
bounds, and nullable no-proposal reason. Report-only results use direction
`NOT_APPLICABLE` because no target direction is authorized.

Legitimate report-only reasons are:

- `DISTANCE_MISSING`;
- `DISTANCE_INVALID`;
- `BASELINE_BELOW_PRODUCT_MIN`;
- `BASELINE_ABOVE_PRODUCT_MAX`;
- `NO_TARGET_ON_GRID`.

`NO_TARGET_ON_GRID` is retained in the closed result catalog for future
versioned grid/domain combinations; it is unreachable under this version's
inclusive `1,000m..40,000m` domain and `100m` grid.

Null or unknown enum values, mismatched distance state/value, missing or
out-of-range submitted reflection values, scores attached to skip/timeout,
negative anchors, and arithmetic overflow are invariant failures. They are not
converted to normal report-only outcomes.

## Consequences

- The same typed input produces the same semantic result independently of
  database state, iteration order, locale, timezone, and process.
- A future AI adapter receives already-frozen bounds and cannot widen them.
- A future proposal validator can require `DISTANCE`, `METRES`, `GTE`, grid
  membership, and inclusive bound membership without re-running policy.
- This ADR does not select/freeze an anchor, persist a coaching input, create a
  job/report/proposal/mission, call a provider, or expose an API.
- `RCV2-32A` owns source identity and input freezing; `RCV2-31A` owns proposal
  schema and membership validation.
