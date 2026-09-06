# RCV2-43/45 distance coaching browser evidence

Status: deterministic local contract verified

## Lineage and boundaries

- Accepted implementation base: `9a97ae9d34cd9923f8baacb4330de184619db7a0`
- Verified implementation HEAD: `d4ffc1f57a2f7e583ca3405ff24e3d541777f45e`
- Browser: pinned `@playwright/test` 1.62.1, Chromium-only Pixel 7 project,
  one worker, zero retries, trace disabled.
- Frontend: the real production Vite build.
- Backend: the real Spring Boot application with a test-runtime-only profile.
- Persistence: disposable PostgreSQL/PostGIS and Redis, migrated by the pinned
  Flyway container.
- Android boundary: only the terminal `AndroidBridge` callback is mocked.
- Provider boundary: deterministic fake `ProviderTransport`; actual OpenAI
  calls were zero.

The raw run directory is ignored and is not a committed evidence surface. It
contains only synthetic data and sanitized diagnostics. The committed compact
aggregate is `docs/v2/fixtures/rcv2-43-45-distance-coaching-e2e-summary.json`.

## Problem, reproduction, and fixes

The browser journey found two production contract gaps.

1. A monthly report represented a run without GPS distance or pace as numeric
   zero. A zero is an actual measurement, while an absent measurement must stay
   absent. Backend report DTOs and aggregation now preserve nullable distance
   and pace, and the React monthly view renders `측정 안 됨`. A measured zero
   remains zero.
2. The React proposal action sent `expectedActiveMissionId` for `MAINTAIN` even
   though that precondition belongs only to `ACCEPT`. The server correctly
   rejected the malformed command with `COACHING_4000`. The API adapter now
   retains the precondition for `ACCEPT` and sends null for `MAINTAIN` and
   `REJECT`.

The remaining corrections were test-harness boundary fixes: isolating the
legacy recovery profile, avoiding duplicate control registration, accepting
HTML frontend health responses, preserving sanitized logs, simulating timeout
without mutating the immutable reflection window, omitting the forbidden
`proposal` property from strict `REPORT_ONLY` output, disambiguating repeated
monthly badges, and separating Vitest from Playwright test discovery.

Implementation commits:

- `a0915cd` — preserve missing monthly measurements;
- `8e277cc` — add the deterministic mobile Chromium journey;
- `f777057`, `35924bc`, `912b364`, `a1af82f`, `0d9b7b5` — isolate and harden
  the test runtime and sanitized diagnostics;
- `9dcc953` — remove the accept-only precondition from maintain/reject;
- `764ec68`, `8eb634d`, `2e372cb`, `1c8b82b` — align timeout, strict output,
  selectors, and test-runner boundaries with their contracts.
- `a51b171` — separate optional manual-retry evidence from automatic recovery;
- `d4ffc1f` — match the Kakao polyline's deferred `setMap` contract in the
  test-only visual adapter.

The production worker continues to release due retryable jobs automatically.
That recovery can legitimately win the race against the optional manual retry
button. For deterministic evidence of the manual path, the test-only profile
places its fallback poll outside the browser run. The journey observes exactly
one failed provider call, clicks the authenticated owner POST, verifies the
same durable job moved to `PENDING` without another call, and then explicitly
wakes the real dispatcher. The second and final fake-provider call reaches
`SUCCEEDED`. This scheduling separation changes neither production retry
semantics nor the immutable job/input contract; it prevents the catalog from
depending on a transient timing window.

## Verified journey

One clean-HEAD mobile browser test created nine distinct phone sessions and
exercised the complete user-visible flow:

1. proposal generation and rejection without a prior mission;
2. proposal acceptance and active mission creation;
3. one retryable provider failure, a user-triggered same-input retry, and
   maintain;
4. reflection timeout followed by a non-retryable schema failure;
5. provider stall, confirmed JVM kill while `PROCESSING`, same-port restart,
   lease recovery, success, and acceptance;
6. `NOT_MET` followed by acceptance that replaces the active mission;
7. `MET`, mission completion, and a new maintain cycle;
8. another `NOT_MET` while the mission remains active;
9. no GPS points, `UNVERIFIABLE/DISTANCE_MISSING`, `REPORT_ONLY`, maintain,
   detailed `측정 안 됨`, and monthly `측정 안 됨` while the measured one-minute
   duration remains visible.

The final database aggregate contains nine sessions, eight `SUCCEEDED` jobs,
one `FAILED_FINAL` job, reflection terminals 4 submitted / 4 skipped / 1 timed
out, evaluations 2 `MET` / 3 `NOT_MET` / 1 `UNVERIFIABLE`, proposal decisions
3 accept / 2 maintain / 1 reject, and one report-only maintain. The retry and
restart scenarios each recorded exactly two deterministic provider calls. The
pre-restart snapshot recorded one attempt and `PROCESSING`, and process death
was confirmed.

## Verification results

- `python3 tools/v2_coaching_journey_contract.py`: PASS; one Playwright test,
  nine sessions, zero retries, actual OpenAI calls zero. Final local run id:
  `20260906T122443Z-27e2d5c9`.
- `python3 tools/v2_coaching_journey_contract.py --screenshot-evidence`: PASS
  at clean commit `d4ffc1f`; 53/53 captures, zero Playwright retries, actual
  OpenAI calls zero. Final visual run id: `20260906T142418Z-21fc9169`. The
  screenshot-only branches add two synthetic sessions for measured-zero and
  phone-finish error presentation, so this run contains 11 sessions while the
  core journey remains nine.
- Final screenshot SHA-256:
  `c7f88611a8c0a732477655e0ee5b98916dac13a0382ee05a10923b132803691c`.
- Cleanup receipt: PASS; disposable containers and network removed.
- `python3 tools/ai_recovery_db_contract.py`: PASS, 103/103 database tests.
- `sh Backend/gradlew -p Backend test --no-daemon`: PASS, 341 discovered,
  231 executed and passed, 110 environment-conditional skips, zero failures or
  errors.
- `npm test`: PASS, 10 files and 23/23 tests.
- `npm run build`: PASS.
- ESLint over every frontend file changed by this work: PASS.
- Repository-wide `npm run lint`: existing baseline remains red with 598 errors
  and 44 warnings in unrelated legacy frontend files. No changed file appears
  in that failure set; fixing the repository-wide lint backlog is outside this
  contract.
- Final `git diff --check`: PASS.

No provider prompt, response, envelope, credential, token, personal data, or
raw log is committed. No physical-device run, production deployment, production
credential check, profile sync, mission cancellation, or late-reflection
carryover is claimed.
