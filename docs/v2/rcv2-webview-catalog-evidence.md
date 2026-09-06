# RCV2 WebView UI catalog evidence

## Purpose and boundary

This evidence inventories the React WebView surface for the accepted distance-only
coaching V2 scope. It is an opt-in visual review artifact, not a replacement for
the deterministic journey assertions.

- Surface: `WEBVIEW`
- Browser profile: Chromium, Playwright `Pixel 7`
- Data: deterministic synthetic fixtures only
- Provider calls: `0` actual OpenAI calls
- Native Android and Wear OS surfaces: outside this WebView evidence boundary
- Successful screenshots: generated only with the explicit
  `--screenshot-evidence` option

The generated catalog is intentionally ignored by Git. The verified local artifact
is:

```text
output/playwright/RCV2-43-45-SCREENSHOT-001/20260906T142418Z-21fc9169/
├── index.html
├── manifest.json
└── 53 PNG captures
```

The manifest records the implementation commit
`d4ffc1f57a2f7e583ca3405ff24e3d541777f45e`. Its SHA-256 recorded by the evidence
run is `06fc9068a084d9d1a765e449e2a7438a5e1c75e487afc2192a438445ab86168a`.

## Result

| Check | Result |
| --- | --- |
| Captures generated | 53 / 53 |
| Classification | 33 `LEGACY_UNCHANGED`, 10 `V2_ADDED`, 10 `V2_CHANGED` |
| Review grouping | 48 `PRODUCT_STATE`, 5 `QA_ERROR_STATE` |
| Manifest order | Sorted by capture filename |
| Human visual QA | All 53 reviewed; corrected captures re-reviewed |
| Sensitive material | No prompt, provider envelope, response body, credential, token, or personal data |
| Full catalog | Local ignored `index.html` plus manifest and PNG files |

Visual QA corrected the initial reflection loading-only capture, off-screen proof
states, raw legacy error text, broken synthetic asset placeholders, guest auth
isolation, manifest ordering, and the test-only Kakao adapter's deferred
`Polyline.setMap(map)` contract before this result was accepted. The Entry result
fixture contains three GPS points, so its catalog map now renders a route rather
than a misleading empty grid.

The eight README journey images under `docs/assets/user-journey/` were refreshed
from this accepted run and downscaled to a 1,200-pixel maximum dimension. They
cover authentication, active running, reflection, coaching proposal, mission
acceptance, measured completion, GPS-missing unverifiable handling, and the
monthly measured-zero versus unmeasured distinction.

## Distance-coaching proof states

| Capture | State | Evidence intent |
| --- | --- | --- |
| `01-reflection-entry.png` | `REFLECTION_WAITING` | Reflection can be saved or skipped after a run. |
| `02-proposal-actions.png` | `SUCCEEDED_PROPOSAL` | A source-free proposal exposes accept/reject actions. |
| `03-active-mission-applied.png` | `ACTIVE_MISSION` | An accepted proposal becomes the active mission. |
| `04-retryable-failure.png` | `FAILED_RETRYABLE_RETRY_ALLOWED` | Retry is exposed only when the server contract allows it. |
| `05-final-failure.png` | `FAILED_FINAL` | A terminal generation failure has no retry action. |
| `06-met-result.png` | `MET_COMPLETED` | Verified distance completion closes the mission. |
| `07-not-met-result.png` | `NOT_MET_ACTIVE` | An unmet mission remains active. |
| `08-unverifiable-no-gps-detail.png` | `UNVERIFIABLE_DISTANCE_MISSING_REPORT_ONLY` | Missing GPS is not synthesized; the result is unverifiable. |
| `09-monthly-missing-measurement.png` | `MONTHLY_DISTANCE_AND_PACE_MISSING` | Missing distance and pace render as unmeasured while real duration remains visible. |
| `10-running-active.png` | `RUNNING_ACTIVE` | The phone run surface shows an active session. |
| `11-home-current-session.png` | `CURRENT_SESSION_RETURN_AND_CANCEL` | The same device can return to or cancel its current session. |
| `12-running-paused.png` | `RUNNING_PAUSED` | Paused controls are visually distinct. |
| `13-processing.png` | `PROCESSING` | Coaching generation shows the shared waiting presentation. |
| `14-source-mission-proposal-actions.png` | `SUCCEEDED_PROPOSAL_WITH_SOURCE` | A proposal can reference the frozen mission source. |
| `15-decision-stale-error.png` | `DECISION_CONFLICT_USER_ERROR` | A stale decision conflict becomes a user-safe error. |
| `16-measured-zero-detail.png` | `MEASURED_ZERO_DISTANCE` | Measured zero remains distinct from a missing measurement. |
| `17-monthly-empty.png` | `MONTHLY_EMPTY` | An empty month is explicit. |
| `18-finish-retry-error.png` | `FINISH_FAILED_RETRYABLE_UI` | A retryable terminal-finish failure keeps the recovery action. |
| `19-report-detail-error.png` | `REPORT_DETAIL_ERROR` | Detail-load failure does not expose internal diagnostics. |

`PENDING` and `PROCESSING` intentionally share capture 13 because they share one
user-visible waiting presentation. Seen/duplicate outcomes have no distinct visual
design. `SKIPPED` and `TIMED_OUT` are covered through their resulting visible state
rather than artificial status-only screenshots.

## Legacy route and modal inventory

| Captures | Coverage |
| --- | --- |
| `20`–`29` | Home, entry, boutique, showroom, friendship, and not-found routes |
| `30`–`48` | All 19 registered settings, alert, user, entry, mission, boutique, privacy, showroom, and common modal steps |
| `49`–`53` | Authentication, login, signup, nickname, and onboarding routes |

The legacy inventory establishes that the WebView routes and modal registry still
render under the deterministic fixture. `LEGACY_UNCHANGED` is a scope
classification, not a pixel-regression assertion.

## Reproduction

Normal deterministic journey validation does not produce a successful screenshot
catalog:

```bash
python3 tools/v2_coaching_journey_contract.py
```

Generate the review-only catalog explicitly:

```bash
python3 tools/v2_coaching_journey_contract.py --screenshot-evidence
```

Open the generated `output/playwright/.../index.html` locally to review the full
catalog and its per-capture route, state, action, expected result, classification,
and proof mapping. Only the small curated journey used by the root README is
versioned under `docs/assets/`.

## Related evidence

- [Distance-coaching deterministic E2E evidence](./rcv2-43-45-distance-coaching-e2e-evidence.md)
- [Distance-only first-completion scope](./adr/0017-distance-only-first-completion-scope.md)
- [Worker dispatch evidence](./pd-187-worker-dispatch-evidence.md)
- [Provider concurrency default and 1A semantics](./pd-187-provider-concurrency-default-2-evidence.md)
