# Finish owner authentication correction evidence

## 1. Result

The production Backend and existing React client now use a stateless Bearer JWT access-token boundary for phone-run creation and completion. The compatibility `userId` query parameter is retained, but it must equal the authenticated JWT subject. Completion persistence also locks and updates only a session owned by that subject.

This document separates verified implementation results from the local after-harness result. The one authorized after run did **not** execute the HTTP/DB scenarios: it stopped during preflight because the original harness launched the production main class from `test.runtimeClasspath`, which also component-scanned a test-only `ContractAdapter`. The actual production `bootJar` started successfully in the same disposable PostgreSQL/Redis/JWT environment and returned actuator health `200`. The harness was corrected to use `bootJar`, statically validated, and intentionally not rerun.

## 2. Source boundary

- predecessor evidence commit: `666bbb02aef0e4be3c764690af797255e6e3ece6`;
- contract commit: `a892531`;
- JWT implementation commit: `16aca5c`;
- owner enforcement commit: `dd3aa31`;
- React propagation commit: `7a482b4`;
- corrected, unexecuted after-harness commit: `a2cc20a60de288162e0809b7da4d3d49ee567e85`;
- branch: `codex/runningcity-finish-owner-auth`.

No production deployment, live account, external provider, secret rotation, or database mutation outside disposable local containers was performed.

## 3. Implemented contract

### 3.1 Token issue and verification

- A successful existing login response preserves its prior fields and adds `accessToken`, `tokenType: "Bearer"`, and `accessTokenExpiresAt`.
- Access tokens are stateless HS256 JWTs containing only `iss`, `sub`, `iat`, and `exp`.
- The subject is the numeric RunningCity user ID.
- Issuer, Base64 signing secret, and TTL are required environment-backed configuration. There is no repository default secret.
- The decoded signing key must contain at least 256 bits. TTL must be positive and no longer than one hour.
- Signature, issuer, and expiry are verified with zero clock skew.
- The security context is stateless and stable JSON `401`/`403` envelopes are returned.

### 3.2 Protected phone-run owner boundary

- `POST /sessions` and `POST /sessions/{sid}/finish` require a Bearer token.
- The compatibility query `userId` must equal the authenticated subject; mismatch is rejected with `403` before the service is invoked.
- The service receives only the authenticated subject.
- Finish persistence selects and locks with `session_id = :sid AND user_id = :uid`. An absent owner/session row returns the existing session-not-found result and stops points, route, reward, and completion-job work.
- `POST /sessions/watch` remains outside this correction and is not claimed as protected.

### 3.3 Existing React client

- The persisted Zustand auth state stores the token and expiration alongside the existing user.
- Login writes the whole session atomically.
- Expired or incomplete persisted auth is cleared before use.
- The shared fetch wrapper adds `Authorization: Bearer …` only to relative non-auth API requests, never to absolute external URLs.
- A `401` clears the local auth session.

## 4. Verification observed

The following checks were actually run and observed:

- focused JWT/security tests: `PASS`, 8 tests;
- focused run owner/service tests: `PASS`;
- `bash Backend/gradlew -p Backend clean build`: `PASS`, 9 tasks;
- `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s tests -v`: `PASS`, 27 tests after adding the harness static tests;
- `PYTHONDONTWRITEBYTECODE=1 python3 tools/ai_recovery_db_contract.py`: `PASS` against disposable PostgreSQL;
- React `npm run build`: `PASS`;
- React Prettier check: `PASS`;
- production `bootJar` startup with disposable PostgreSQL, Flyway, Redis, required JWT settings, and loopback-only HTTP: `GET /api/v1/actuator/health` returned `200`;
- `git diff --check`: `PASS`.

React ESLint was not runnable because the existing ESLint configuration imports the absent `eslint-plugin-jsx-a11y` package. No unrelated dependency was added. `npm ci` also reported 14 existing audit findings (1 low, 1 moderate, 12 high); no audit fix was authorized or applied.

## 5. After-harness receipt

The single local after invocation produced:

- artifact: `RCV2-FINISH-OWNER-AUTH-AFTER-001`;
- run: `20260901T221153Z-64502901`;
- status: `PREFLIGHT_STOP`;
- reason: `LEGACY_STARTUP_TIMEOUT:None`;
- HTTP/DB owner scenarios executed: `false`;
- containers removed: `true`;
- network removed: `true`;
- raw directory and files made read-only: `true`;
- raw checksum verification: `PASS`.

Raw file digests:

- `run-manifest.json`: `52ac257f926d7a06f0eaa79b57e7ff4fbfefd21e5ba1c0cc6aa65131fc35734b`;
- `cleanup-receipt.json`: `c20c718efb95e14432909eeba6ee824d5400a27ee0d773b0e443faeda17481fc`;
- `sha256.json`: `99ee00c23b024eb6d43171acc6db39225707fd6509efc0c645975048dcb352b2`.

The local-only raw package is under `.evidence/raw/RCV2-FINISH-OWNER-AUTH-AFTER-001/20260901T221153Z-64502901/` and is ignored by Git. It contains no token, password, JWT signing secret, real account, raw GPS/heart-rate record, prompt, or report body. Local cleanup or worktree removal can destroy it.

### 5.1 Diagnosed harness cause and correction

The startup log from a separate disposable diagnostic showed the test-only nested configuration `AiRecoveryContractApplication.ContractAdapter` being discovered while launching `RunningCityApplication` from `test.runtimeClasspath`; it then failed because its contract-provider property was intentionally absent in the production profile. This did not indicate a production application failure.

The harness now builds and starts the production `bootJar` for the LEGACY context while retaining the test runtime classpath only for the purpose-built recovery contract application. Static tests pin this distinction. Per the one-shot evidence rule, the corrected harness was not executed in this task, so no end-to-end after `PASS` claim is made.

## 6. Before-to-after assessment and non-claims

The previous evidence proved that unauthenticated caller-controlled `userId` could complete another user's session. The code and focused tests now establish the intended authentication, principal/query equality, and repository owner predicates. Because the corrected after harness was not executed, this task does not claim a new local HTTP/DB end-to-end proof of that transition.

The following prior defects were intentionally not corrected and must remain separate work:

- client-supplied rewards are not yet replaced by server-authoritative reward calculation;
- a second finish can still overwrite terminal summary fields;
- therefore a frozen AI input can still differ from the later current summary;
- refresh tokens, revocation, key rotation, and watch-upload identity correction are not implemented.

Existing at-most-once reward application and single AI job/report behavior were preserved by the focused and existing recovery tests, but the stopped after run adds no new runtime evidence for them.

## 7. Rollback

The correction is additive and can be reverted in reverse order at the commit boundary: React propagation (`7a482b4`), owner enforcement (`dd3aa31`), JWT issue/verification (`16aca5c`), and contract documentation (`a892531`). Runtime rollout additionally requires supplying the three JWT environment values; removing them fails closed at application startup rather than silently using a default key.
