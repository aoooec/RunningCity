# ADR 0008: Owner-scoped run resource guard

Status: accepted for `RCV2-14`

Decision date: 2026-09-03

## Context

Wave 1A established a stateless Bearer JWT boundary for phone run creation and
completion. It also introduced the reusable `CurrentUser` abstraction, protected
future `/v2/**` routes, and made phone finish lock and update a run only when both
the session ID and authenticated owner ID match.

That correction does not make ownership automatic for a new session-scoped
resource. Authentication proves who the caller is; each resource query must still
prove that the caller owns the referenced finalized run. Legacy report queries and
the uncommitted reflection prototype are not an owner-guard contract.

## Decision

1. `CurrentUser.requireUserId()` is the sole caller-identity source for new V2
   owner resources. Query, path, or body `userId` values are not authority.
2. A run-domain access contract exposes only two reflection-agnostic checks:
   a snapshot read check and a mutation parent-lock check.
3. Both checks bind positive `session_id`, positive authenticated `user_id`, and
   `end_time IS NOT NULL`. Cross-owner, unknown, incomplete, zero, and negative
   identifiers all produce the same absent result.
4. The mutation check selects the matching parent `FOR UPDATE`. It requires an
   already active, non-read-only caller transaction. The adapter never starts its
   own transaction, so the lock remains held through a future child mutation.
5. The snapshot read result is not a capability and must not authorize a later
   child lookup by session ID alone. A future child read, including reflection
   read, must join the child to the owned finalized `run_session` predicate in the
   same SQL statement.
6. Future reflection submit, edit, or explicit skip may use the parent mutation
   lock only inside the same transaction that changes the reflection child state.
7. Missing ownership is non-enumerating. The access contract does not distinguish
   a foreign session from an unknown or incomplete session and performs no write.

## Verification contract

Focused tests must prove:

- the real `/v2/**` security chain invokes `CurrentUser` and accepts only a valid,
  positive numeric JWT subject;
- missing, malformed, expired, nonnumeric, zero, and negative identities fail
  closed;
- PostgreSQL read and lock checks accept only an owned finalized run;
- every absent category has the same result and leaves the run unchanged;
- a valid lock call without an active caller transaction fails before SQL;
- while the caller transaction owns the parent lock, a synchronized competing
  parent update cannot pass.

## Consequences

This guard is a prerequisite, not a reflection implementation. `RCV2-10` still
owns reflection DDL, entity, child repositories, API shapes, submit/read/edit/skip
semantics, terminal reasons, and late-edit behavior. It must use an owner-joined
child read and keep the parent lock and child mutation in one transaction.

Legacy auth/report routes, production identity-provider integration, refresh and
revocation, key rotation, active-user revalidation, unrelated security work,
public/deploy work, and the canonical dirty reflection prototype remain unchanged
and out of scope.
