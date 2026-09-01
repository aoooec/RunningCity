# ADR 0003: Fail closed on client-supplied phone-finish rewards

## Status

Accepted for the bounded Correction B.

## Context

`FinishRequest.rewards` is part of the existing phone-finish request shape, but its `exp` and `credit` values are chosen by the caller. The database currently uses `run_session.rewards_meta` as a per-session first-write marker and adds those caller values to `users.total_exp` and `users.total_credit`.

No server-owned run-reward policy or reward-eligibility model exists yet. A fixed server reward would still be farmable through repeated ENTRY session creation. Silently ignoring a non-null reward would also hide an invalid and potentially hostile caller assumption.

## Decision

For `POST /sessions/{sid}/finish`:

- keep the optional `rewards` object in `FinishRequest` for wire compatibility;
- reject every non-null `rewards` object, including `{}` and `{ "exp": 0, "credit": 0 }`;
- return HTTP `400` with stable code `RUN_4009` before invoking mutable finish work;
- defensively enforce the same rule at the service boundary;
- when `rewards` is absent or JSON `null`, finish the owner session normally;
- do not write `run_session.rewards_meta` and do not change `users.total_exp` or `users.total_credit`;
- remove reward application from the phone-finish repository operation;
- keep authentication, principal/query equality, and session-owner predicates from Correction A unchanged;
- make the representative React finish helper omit `rewards` even when its in-memory `RunningSession` contains presentation-only reward state.

The error message is `클라이언트 보상 입력은 허용되지 않습니다.`.

## Transaction and no-mutation boundary

A rejected request must not change the run row, GPS points, route, user totals, reward metadata, or AI generation job/report state. It must not invoke the completion router or completion job port.

A null-reward owner finish may update the run summary and run data and may continue the existing AI completion flow, but its reward state and user totals remain unchanged.

## Compatibility

The request field remains deserializable, so older clients receive an explicit policy error instead of an unknown-field failure. The success response shape is unchanged. The React helper sends the same finish payload minus the optional `rewards` property.

## Non-goals

This correction does not add a fixed `800/40` policy, reward ledger, eligibility window, active-entry/proximity/participant/attestation checks, mission changes, terminal-summary immutability, refresh/revocation, watch authentication, deployment, or a new after run.
