# RCV2-40/42/41 Mission Evaluation Evidence

Status: local contract verified

## Lineage

- Accepted exact base: `be7aa42b70f5844a0bbc3d02772acb3dd35aae90`
- Contract correction: `03741c4` — mission-evaluation boundary and final UI matrix
- Active-session contract: `8e0ab45` — one open selected session and explicit cancel
- Evaluation contract: `9137108` — exact distance evaluation and append-only history
- Coaching linkage: `dcfb51b` — compatible `RUN_COACHING_V1` schema 2
- Verified tree before this evidence commit: `761b414491839c3ac52c43ee0a46dc4ca8e635ad`
- Independent-audit correction: `1946d3a` — stop after snapshot conflict
- Verified implementation tree after correction: `9fbfb8ef6e459900b4939fc51fc02a21b751d941`

## Implemented contract

- Only a newly admitted `COACHING_V1 + NORMAL + PHONE` original create is
  serialized on the owner row and limited to one open selected session. The
  database partial unique index is the final race defense. Existing Entry,
  watch, and legacy creation paths retain their prior behavior.
- Owner-scoped `GET /v2/coaching/sessions/current` is a pure read. Explicit
  cancellation uses the authenticated principal, accepts no client `userId`,
  hides non-owned sessions with `404`, is idempotent after cancellation, and
  conflicts after finish. Finish and cancel take the same owner-first lock order
  so exactly one terminal transition wins.
- Selected creation freezes the nullable ACTIVE mission identity in the session
  under `RCV2-COACHING-SESSION-BINDING-001`. Existing rows are not backfilled.
- A finalized, non-cancelled bound session is evaluated from its exact immutable
  distance snapshot with `DISTANCE GTE METRES`. Target distance or greater is
  `MET`; a lower available distance is `NOT_MET`; missing or invalid distance is
  `UNVERIFIABLE`.
- Evaluation rows copy the exact session, owner, mission criteria, snapshot,
  finish fingerprint, outcome, and completion fact. They are append-only and
  unique per session/evaluator version.
- Concurrent sessions may both preserve a true `MET` fact, while owner
  serialization, a conditional mission transition, and a partial unique index
  allow only one `completion_applied` and one `completed_by_session_id`.
- Post-finish processing is ordered snapshot, evaluation, then coaching
  readiness. A bounded reconciler repairs committed snapshots that did not reach
  evaluation. New bound sessions with a mission cannot become ready before the
  matching evaluation exists; retained schema-1 sessions keep their prior path.
- Any snapshot materialization exception, including
  `CONFLICT_PAYLOAD_MISMATCH`, returns immediately without invoking mission
  evaluation or coaching readiness. A retained but conflicting snapshot can
  therefore never advance stale or mismatched distance facts downstream.
- New binding-contract inputs use `RUN_COACHING_V1` schema 2 and freeze the exact
  prior-evaluation identity and outcome. The resolver reconstructs and rehashes
  both schema 1 and schema 2. Provider projection uses
  `RUN_COACHING_PROMPT_V2` for schema 2 and sends only the approved evaluation
  outcome, reason, target, and evidence marker—not internal identities.
- Schema-1 canonical bytes, retry/replay behavior, and prompt pairing remain
  accepted without backfill or rewrite.

## Database enforcement

- V17 adds nullable mission-at-start and cancellation state, immutable binding
  and terminal-cancel guards, owner/mission foreign keys, and the one-open-row
  partial unique index.
- V18 adds immutable evaluation history with exact composite foreign keys to the
  bound session, mission criteria, and distance snapshot, plus one-completion
  enforcement per mission.
- V19 adds exact prior-evaluation linkage to coaching inputs and permits only the
  valid schema/prompt pairs: schema 1 with `RUN_COACHING_PROMPT_V1`, or schema 2
  with `RUN_COACHING_PROMPT_V2`.

## Verification

- Backend clean build: `264` total tests, `174` executed and passed, `90`
  database-dependent tests skipped, `0` failures or errors.
- Disposable PostgreSQL/PostGIS/Flyway upgrade contract: `94/94` executed and
  passed with no skips, failures, or errors. The run starts from an empty
  database, applies staged historical targets with retained legacy rows, then
  upgrades through V19 and executes the full DB regression set.
- Directly covered: concurrent selected create; stable conflict; current read;
  owner isolation; cancel idempotency; cancel-before-finish and
  finish-before-cancel; Entry/watch compatibility; exact GTE boundaries;
  missing/invalid evaluation; concurrent MET facts with one completion;
  snapshot/evaluation/readiness ordering; schema-1 replay; schema-2 canonical
  round trip, relational linkage, and privacy-bounded provider projection.
- Existing durable AI recovery E2E after the audit correction: PASS at
  `.evidence/raw/RCV2-AI-RECOVERY-001/20260905T123811Z-e04c4567`.
- Frontend production build (`npm run build`): PASS. No client test script is
  defined. Existing lint configuration cannot start because
  `eslint-plugin-jsx-a11y` is referenced but absent from the lockfile; no client
  dependency was changed in this backend-only slice.
- Final whitespace check before evidence: PASS.

## Deliberate limits

- No React/current-session/cancel UI, automatic cross-device attach, automatic
  expiry or cancellation, hard delete, or mission auto-successor was added.
- No live-provider call, credentials, production provider wiring, deployment,
  canary, or production activation was performed.
- Existing daily, weekly, and monthly reward behavior is unchanged.
- Career, resume, and portfolio documents remain unchanged until RC-REP-01 is
  complete.
