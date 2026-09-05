# RCV2-33~35 Mission, Decision, and Seen Evidence

Status: local contract verified

## Lineage

- Accepted base: `3e1903dc81fc3587caca1375b08e4e1ac057b08b`
- Implementation commits:
  - `812bf73` — frozen coaching-mission source foundation
  - `2d269e8` — explicit proposal and report-only mission decisions
  - `131924d` — pure unseen reads and one-way seen receipts
  - `6ae99cf` — terminal decision conflict ordering
  - `d9f51e1` — owner, immutability, and concurrency invariants

## Implemented contract

- Coaching missions are separate from the existing daily and weekly reward missions.
- The database permits at most one `ACTIVE` coaching mission per owner and
  preserves terminal `COMPLETED`, `REPLACED`, and `CANCELLED` rows.
- A newly created coaching input alone may freeze the eligible mission source.
  Existing inputs are never backfilled and decision-time latest-mission lookup
  is not used.
- Frozen source identity includes owner, session, mission, source state, criteria
  version and hash, metric, operator, unit, and target.
- Proposal decisions accept only `type`, `expectedActiveMissionId`, and
  `profileSync=NONE`; target, source, and owner are server-derived.
- With a frozen source, `ACCEPT` replaces only the exact still-active mission or
  starts a new mission after the frozen source was completed. `MAINTAIN` retains
  the active source or creates a new cycle from the completed immutable criteria.
- Without a frozen source, only `ACCEPT` and `REJECT` are available.
- A successful `REPORT_ONLY` result with a frozen source exposes a distinct,
  user-triggered maintain action. It retains an active source or creates one new
  cycle from a completed source. It is not a proposal decision.
- Same-action retries return the retained mission as a `200` no-op. Different
  proposal decisions, stale expected-active identities, changed source state or
  criteria, and an unrelated active mission fail with `409`.
- Result and unseen reads are pure. Seen is a separate one-way receipt mutation;
  repeated and concurrent requests converge on one receipt.
- All added APIs are authenticated under `/v2/**`, derive the owner from the
  Bearer principal, accept no query `userId`, and hide missing and non-owned
  session resources with the same `404` boundary.

## Database enforcement

- Partial unique index on `owner_user_id` for `status='ACTIVE'`.
- Per-owner transaction serialization before decision or maintain transitions.
- Composite owner foreign keys across activation session/result, source mission,
  completed session, decisions, actions, frozen input, and seen receipt.
- Immutable proposal decisions, report-only actions, frozen mission sources,
  mission criteria and terminal states, and seen timestamps.
- Explicit activation origin separates proposal decisions from report-only
  source maintenance.

## Verification

- Clean backend build: `256` total tests, `168` executed and passed, `88`
  database-dependent tests skipped, `0` failures or errors.
- Fresh PostgreSQL/PostGIS/Flyway contract: `92/92` executed and passed with no
  skips or failures. This includes owner isolation, source immutability,
  source-less fail-closed behavior, ACTIVE/COMPLETED source decisions, exact
  replacement, same/different concurrent decisions, max-one active mission,
  report-only maintain convergence, pure unseen reads, and concurrent seen
  receipt convergence.
- Existing durable generation and recovery E2E: PASS at
  `.evidence/raw/RCV2-AI-RECOVERY-001/20260905T105118Z-a4f34bae`.
- Final diff whitespace check: PASS.

## Deliberate limits

- Wave 4 run evaluation is not connected. Tests prepare `ACTIVE` and
  `COMPLETED` source states directly; they do not claim automatic
  `MET`/`NOT_MET`/`UNVERIFIABLE` evaluation.
- `FAILED_FINAL` remains in the existing failure flow and is not treated as a
  report-only result.
- No automatic successor mission, mutable latest-source fallback, historical
  backfill, profile-goal synchronization, client UI, live provider/key,
  deployment, canary, or production activation is included.
- Existing daily/weekly rewards and career documents are unchanged.
