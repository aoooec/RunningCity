# ADR 0002: Finish Owner Authentication Contract

Status: accepted for `RC-REP-01` correction A

Decision date: 2026-09-02

## Context

The Wave 1A before-evidence at product successor `666bbb0` showed that the phone
run create and finish endpoints accepted a request `userId` without an authenticated
principal. A caller using role B could finish a session persisted for role A. The
repository selected and updated the session by session ID alone.

This correction closes only the caller/owner boundary. Client-supplied rewards and
repeat-finish terminal mutation remain separately recorded defects for corrections
B and C.

## Decision

1. Login issues a short-lived HMAC-SHA-256 JWT access token using Spring Security's
   JWT encoder and resource-server verifier.
2. The token contains only issuer, subject, issued-at, and expiry claims. The subject
   is the numeric user ID. No profile or credential field is included.
3. Signing material, issuer, and lifetime come from external configuration. Main
   source contains no signing default. Tests use an explicit synthetic key and a
   controlled clock.
4. The API is stateless. Phone run create, phone run finish, and future `/v2/**`
   owner endpoints require a valid Bearer token. Login, signup, health, and CORS
   preflight remain public. Existing unrelated V1 endpoints are not newly protected
   by this work item.
5. Existing run `userId` query parameters remain temporarily for compatibility, but
   are not authority. They must equal the authenticated subject or the request is
   rejected with the existing stable forbidden response.
6. Run create uses the authenticated subject. Run finish additionally qualifies the
   repository lock/update by both session ID and owner user ID in the same
   transaction. Missing or mismatched ownership returns the existing non-enumerating
   session-not-found response and leaves the database unchanged.
7. Login response fields remain unchanged and access-token metadata is additive.

## Client boundary

The representative mobile client is the React application hosted in Android WebView.
Login state already uses a persisted Zustand `auth` store backed by Web Storage, and
all representative create/finish calls use the common fetch wrapper. The access
token is therefore added to that existing store and attached by the common wrapper;
no second Android credential store or bridge API is introduced.

Persisting a bearer token in Web Storage means injected JavaScript in the same
origin could read it. The current WebView also enables DOM storage and debugging in
development. This correction limits exposure with a short token lifetime and clears
the stored session on an unauthorized response, but it does not claim XSS resistance,
hardware-backed storage, refresh rotation, or session revocation. Replacing this
storage boundary requires a broader client-auth architecture decision and is not
part of correction A.

The Android native watch-upload path calls `/sessions/watch`; that route is not phone
create/finish and is not newly protected here. Watch identity is a separate contract.

## Stable failure contract

- missing, malformed, bad-signature, wrong-issuer, or expired token: HTTP `401`,
  `COMMON_4010`;
- authenticated subject differing from the compatibility query `userId`: HTTP `403`,
  `COMMON_4030`;
- authenticated non-owner attempting a known or unknown session ID: HTTP `404`,
  `RUN_4040`;
- authenticated owner: existing create/finish response and recovery-job flow.

Authentication failures do not echo token content, claims, or parsing details.

## Consequences

The owner invariant becomes defense-in-depth: the security filter establishes an
authenticated subject, the controller rejects compatibility-parameter mismatch, and
the repository enforces ownership atomically. The query parameter can be removed in
a later breaking-contract migration after all clients have moved to principal-only
requests.

This work does not add refresh tokens, token inventory, revocation, rotation
infrastructure, social login, roles, organization permissions, or an authentication
database schema. It also does not change reward authority, reward values, repeat
finish behavior, terminal state, AI input replacement, or report supersession.
