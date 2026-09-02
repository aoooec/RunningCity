# ADR 0005: Route-derived distance fact fixture

- Status: Accepted
- Date: 2026-09-03
- Issue: RCV2-11
- Contract fixture: `RCV2-DISTANCE-FACT-FIXTURE-001`

## Problem

A finished run currently has two distance observations with different trust
properties. `run_session.total_distance` is reported by the client in the finish
summary. `run_route.length_m` is persisted after the server builds a route from
ordered GPS points and measures the unsimplified route geometry.

Treating both as interchangeable would make coaching results depend on an unstated
source preference. Keeping the database `DOUBLE PRECISION` value unchanged in a
snapshot would also allow irrelevant floating-point representation differences to
change hashes or equality checks. Finally, absence of a route, a stationary `0 m`
route, and a corrupt numeric value are materially different states and must not be
collapsed.

## Decision

### Authority and meaning

The first coaching fact is distance only. Its authoritative source is the persisted
`run_route.length_m` value and its source identifier is `ROUTE_DERIVED`.

`ROUTE_DERIVED` means a reproducible GPS-route-derived observation. It is not a
claim of universal or ground-truth distance: GPS omission, sampling, and noise can
affect it. The client-provided `run_session.total_distance` remains a non-authority
observation for a later discrepancy comparison. It is not a fallback when the
route-derived source is missing or invalid.

The unit is `METRES`. No conversion to kilometres occurs in this contract.

### Canonical representation

The input boundary is nullable Java `Double`, matching the current repository
projection. An available canonical fact contains a signed Java `long` in the range
`0..Long.MAX_VALUE`, representing a whole number of metres.

Validation and conversion happen exactly once and in this order:

1. `null` produces status `MISSING` and reason `SOURCE_MISSING`.
2. `NaN` or either infinity produces status `INVALID` and reason `NON_FINITE`.
3. A finite value less than zero produces status `INVALID` and reason `NEGATIVE`.
   IEEE negative zero is not less than zero and is therefore valid `0 m`.
4. A remaining value is converted with
   `BigDecimal.valueOf(value).setScale(0, RoundingMode.HALF_UP).longValueExact()`.
5. Exact `long` conversion failure, including a rounded value outside the signed
   64-bit range, produces status `INVALID` and reason `OUT_OF_RANGE`.
6. Success produces status `AVAILABLE`, reason `NONE`, and the canonical value.

`Math.round` is not permitted because its overflow saturation could turn an
out-of-range input into an apparently valid boundary value.

### Result shape and invariants

The isolated result contains only:

- source: always `ROUTE_DERIVED`;
- unit: always `METRES`;
- status: `AVAILABLE`, `MISSING`, or `INVALID`;
- canonical whole-metre value: present only for `AVAILABLE`;
- reason: `NONE`, `SOURCE_MISSING`, `NON_FINITE`, `NEGATIVE`, or
  `OUT_OF_RANGE`.

The type must reject internally contradictory combinations. `AVAILABLE` requires a
non-negative value and reason `NONE`. `MISSING` requires no value and reason
`SOURCE_MISSING`. `INVALID` requires no value and one of its three bounded invalid
reasons.

## Deterministic fixture matrix

| Nullable `Double` input | Status | Reason | Canonical metres |
| ---: | --- | --- | ---: |
| `null` | `MISSING` | `SOURCE_MISSING` | absent |
| `NaN` | `INVALID` | `NON_FINITE` | absent |
| `+Infinity` | `INVALID` | `NON_FINITE` | absent |
| `-Infinity` | `INVALID` | `NON_FINITE` | absent |
| `-0.1` | `INVALID` | `NEGATIVE` | absent |
| `-0.0` | `AVAILABLE` | `NONE` | `0` |
| `0.0` | `AVAILABLE` | `NONE` | `0` |
| `0.49` | `AVAILABLE` | `NONE` | `0` |
| `0.50` | `AVAILABLE` | `NONE` | `1` |
| `1234.49` | `AVAILABLE` | `NONE` | `1234` |
| `1234.50` | `AVAILABLE` | `NONE` | `1235` |
| `Double.MAX_VALUE` | `INVALID` | `OUT_OF_RANGE` | absent |

Each row is a direct unit fixture. Tests also enforce result-shape invariants and
prove that conversion is deterministic for repeated calls.

## Scope boundary

RCV2-11 adds only the contract, isolated fact type, canonicalizer, and deterministic
unit fixture. It does not:

- add or change a database table, column, migration, repository query, or API;
- wire the canonicalizer into run completion, analysis persistence, AI input, or a
  provider;
- assign an arbitrary product maximum, tolerance, mismatch threshold, or quality
  policy;
- interpret client-reported distance as authority or fallback;
- include duration, pace, cadence, heart rate, elevation, rewards, reflection, or a
  mission target.

RCV2-12 will own reading the eligible `NORMAL + PHONE + CREATE_THEN_FINISH` source
fact and persisting an immutable analysis snapshot. That work must preserve the
source, unit, canonical value, status, reason, and contract version fixed here.

## Consequences and residual risk

This decision makes the value reproducible and suitable for later immutable hashing,
but does not make GPS intrinsically accurate. A missing or invalid route remains
explicit instead of silently trusting the client summary. Product eligibility and
discrepancy policy remain deliberately undecided and cannot be inferred from this
fixture.
