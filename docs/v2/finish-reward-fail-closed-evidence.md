# Finish reward fail-closed correction evidence

## 1. Result

Correction B prevents phone-finish callers from choosing EXP or credit while no server-owned run-reward eligibility policy exists.

- The existing optional `FinishRequest.rewards` shape remains deserializable for compatibility.
- Any non-null value, including `{}` and `{ "exp": 0, "credit": 0 }`, returns HTTP `400` with stable code `RUN_4009` and message `클라이언트 보상 입력은 허용되지 않습니다.`.
- Rejection occurs before the finish service, repository, completion router, or AI completion port can mutate state.
- An absent or JSON-null reward allows the authenticated owner finish to proceed.
- Phone finish no longer writes `run_session.rewards_meta` or changes `users.total_exp` and `users.total_credit`.
- The representative React finish helper removes `rewards` from its outbound payload while leaving presentation-only economy and chip UI unchanged.

## 2. Source boundary and commits

- exact clean predecessor: `d95edde5af2b1d21fa72f2c689823c750f10e36d`;
- branch: `codex/runningcity-finish-reward-fail-closed`;
- contract: `21a070d879e872309fab49220b5b9f38d22ab9fa`;
- Backend fail-closed policy: `1cdf57fde4d6a90a7bd4db6505688321b58214b2`;
- bounded React caller: `9a017db8215f325eb64de18b03122ba244da4457`;
- approved nullable `clientKey` binding correction: `0b0666b57df36c737ea5968afc4ecad5fd6abaf8`;
- focused and DB-backed tests: `17ea3bcfdc1001bf84933f3e7f289a87791dc5dd`.

The canonical dirty checkout, the Correction A worktree and branch, and its stopped raw artifact were not modified. No deployment, PR, push, production data, live account, or external provider was used.

## 3. Implemented fail-closed boundary

### 3.1 Stable request policy

`RunResponseCode.CLIENT_REWARDS_NOT_ALLOWED` owns HTTP `400` / `RUN_4009`. The controller checks rewards only after Correction A has established the authenticated principal and compatibility-query match, so an owner mismatch remains `403`. A matching owner with any non-null rewards is rejected before `RunService.finishSession` or the generation router is invoked.

`RunService.finishSession` repeats the non-null check defensively for non-controller callers. It does so before time, GPS, repository, points, route, and completion-job work.

### 3.2 Zero server reward

The phone-finish repository operation now updates only the authenticated owner's session summary, records, time, and optional client key. The caller-reward parameters, `rewards_meta` assignment, and `users` accumulator update were removed from that SQL operation. Its owner lock and explicit `session_id = :sid AND user_id = :uid` update predicate remain.

The optional `clientKey` parameter is explicitly bound as SQL `VARCHAR`. This preserves null semantics and fixes PostgreSQL type inference for the required null-reward success path; it does not change SQL policy or schema.

### 3.3 React caller

`completeEntrySession` copies the existing `RunningSession`, deletes its optional `rewards` property, and posts the remaining payload. The in-memory reward type and the unrelated result/chip UI were deliberately left intact.

## 4. No-mutation and success evidence

Focused controller and service tests prove:

- `{}`, zero, and nonzero reward objects produce the stable HTTP error envelope;
- rejected controller requests never call the finish service or generation router;
- direct service calls with non-null rewards never call the repository or completion port;
- null-reward owner finish still passes the authenticated subject to the existing owner-scoped flow;
- owner mismatch behavior from Correction A remains covered.

The PostgreSQL/Flyway contract executed two reward-specific DB tests with zero failures:

1. For `{}`, zero, and nonzero rewards, an exact before/after snapshot remained identical across run start/end/summary, `rewards_meta`, owner EXP/credit, GPS count, route count, AI job count, and report count. The completion port had no interaction.
2. A null-reward owner finish succeeded, persisted the summary and one GPS point, invoked the completion port, retained `rewards_meta IS NULL`, and kept seeded owner totals exactly at `303 EXP / 404 credit`.

## 5. Validation observed

- focused run tests on the approved nullable-binding correction: `PASS`; rerun count after approval: exactly `1`;
- PostgreSQL/Flyway DB contract on that correction: `PASS`; rerun count after approval: exactly `1`;
- full `bash Backend/gradlew -p Backend clean build`: `PASS`, 9 tasks;
- `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s tests -v`: `PASS`, 27 tests;
- React `npx prettier --check src/entities/entry/api/session.ts`: `PASS`;
- React `npm run build`: `PASS`;
- `git diff --check`: `PASS`.

The first DB validation attempt before the approved nullable-binding correction stopped with PostgreSQL `could not determine data type of parameter $20` for a null `clientKey`. No mutation occurred. Work stopped, the blocker was reported, and only the explicitly approved `VARCHAR` binding was added before the single successful rerun.

React ESLint could not start because the existing `eslint.config.js` imports the absent `eslint-plugin-jsx-a11y` package. No unrelated dependency was added. `npm ci` reported the same 14 existing audit findings: 1 low, 1 moderate, and 12 high. No audit fix was applied.

## 6. Evidence boundary and residual risks

No after one-shot was executed for Correction B. The stopped Correction A artifact was not rerun or overwritten. A new integrated A+B+C after run remains subject to separate approval after the terminal correction.

This correction intentionally does not implement:

- fixed `800/40` or any other server run-reward policy;
- a reward ledger, eligibility window, active-entry, proximity, participant, or attestation model;
- team or chip rewards;
- terminal-summary immutability or finalized re-finish rejection;
- refresh/revocation, watch authentication, or all-API authentication;
- daily or weekly mission changes.

Because phone finish now awards nothing, repeated ENTRY session creation cannot farm phone-finish rewards in this boundary. Unknown older callers that still send a non-null rewards property will receive explicit `RUN_4009` until they omit it. Only the representative checked-in React helper was changed; external callers remain an operational compatibility risk.

## 7. Rollback

Rollback can revert, in reverse order, the test commit, nullable-binding correction, React caller change, Backend fail-closed change, and ADR. Reverting only the Backend fail-closed change would restore the unsafe caller-controlled accumulator path and is not a safe partial rollback.
