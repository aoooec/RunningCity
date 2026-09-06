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
output/playwright/RCV2-43-45-SCREENSHOT-001/20260906T144714Z-6a773876/
├── index.html
├── manifest.json
├── product-intro/
│   └── 13 PNG captures
└── product-validation/
    └── 41 PNG captures
```

The manifest records the implementation commit
`81ece62ab91d5e2422bc5128a40304b8f0698941`. Its SHA-256 recorded by the evidence
run is `896accf5a8611a844cb6f138389fb96f8a514e036e86010d03a9ec337f10d19c`.

## Result

| Check | Result |
| --- | --- |
| Captures generated | 54 / 54 |
| Classification | 33 `LEGACY_UNCHANGED`, 10 `V2_ADDED`, 11 `V2_CHANGED` |
| Artifact grouping | 13 `PRODUCT_INTRO`, 41 `PRODUCT_VALIDATION` |
| Review grouping | 49 `PRODUCT_STATE`, 5 `QA_ERROR_STATE` |
| Manifest order | Sorted by capture filename |
| Human visual QA | All 54 checked for framing; focus-affected and curated captures re-reviewed at full size |
| Sensitive material | No prompt, provider envelope, response body, credential, token, or personal data |
| Full catalog | Local ignored `index.html` plus manifest and PNG files |

The prior capture helper temporarily added half a scroll-container height as
bottom padding and then centered the focused element. That test-only mutation,
not the product layout or Playwright `fullPage` expansion, caused the large gap
between short content and the bottom navigation. Every prior PNG was exactly the
Pixel 7 viewport size. The corrected helper captures that viewport directly,
centers focused controls without changing layout, and preserves the product's
bottom-navigation placement.

The artifact now separates normal, representative product states from recovery,
error, processing, missing-measurement, empty, and compatibility states both in
the manifest/index and in physical directories. Visual QA also retains the
earlier corrections for product-natural copy, local assets, guest isolation,
manifest ordering, and the test-only Kakao adapter's deferred
`Polyline.setMap(map)` behavior.

The eight README journey images under `docs/assets/user-journey/` were refreshed
only from `product-intro/` and downscaled to a 1,200-pixel maximum dimension.
Their order is Home, active running, reflection, source-aware coaching,
accepted mission, measured completion, normal monthly history, and Showroom.
No processing, retry, error, or missing-measurement capture is used by README.

## Distance-coaching proof states

| Capture | State | Evidence intent |
| --- | --- | --- |
| `product-intro/01-reflection-entry.png` | `REFLECTION_WAITING` | Reflection can be saved or skipped after a run. |
| `product-intro/02-proposal-actions.png` | `SUCCEEDED_PROPOSAL` | A source-free proposal exposes accept/reject actions. |
| `product-intro/03-active-mission-applied.png` | `ACTIVE_MISSION` | An accepted proposal becomes the active mission. |
| `product-validation/04-retryable-failure.png` | `FAILED_RETRYABLE_RETRY_ALLOWED` | Retry is exposed only when the server contract allows it. |
| `product-validation/05-final-failure.png` | `FAILED_FINAL` | A terminal generation failure has no retry action. |
| `product-intro/06-met-result.png` | `MET_COMPLETED` | Verified distance completion closes the mission. |
| `product-validation/07-not-met-result.png` | `NOT_MET_ACTIVE` | An unmet mission remains active. |
| `product-validation/08-unverifiable-no-gps-detail.png` | `UNVERIFIABLE_DISTANCE_MISSING_REPORT_ONLY` | Missing GPS is not synthesized; the result is unverifiable. |
| `product-intro/09-monthly-history.png` | `MONTHLY_MEASURED_HISTORY` | Normal measured history shows run facts with mission completion. |
| `product-validation/09-monthly-missing-measurement.png` | `MONTHLY_DISTANCE_AND_PACE_MISSING` | Missing distance and pace render as unmeasured while real duration remains visible. |
| `product-intro/10-running-active.png` | `RUNNING_ACTIVE` | The phone run surface shows an active session. |
| `product-validation/11-home-current-session.png` | `CURRENT_SESSION_RETURN_AND_CANCEL` | The same device can return to or cancel its current session. |
| `product-validation/12-running-paused.png` | `RUNNING_PAUSED` | Paused controls are visually distinct. |
| `product-validation/13-processing.png` | `PROCESSING` | Coaching generation shows the shared waiting presentation. |
| `product-intro/14-source-mission-proposal-actions.png` | `SUCCEEDED_PROPOSAL_WITH_SOURCE` | A proposal with an existing target exposes accept/maintain actions. |
| `product-validation/15-decision-stale-error.png` | `DECISION_CONFLICT_USER_ERROR` | A stale decision conflict becomes a user-safe error. |
| `product-validation/16-measured-zero-detail.png` | `MEASURED_ZERO_DISTANCE` | Measured zero remains distinct from a missing measurement. |
| `product-validation/17-monthly-empty.png` | `MONTHLY_EMPTY` | An empty month is explicit. |
| `product-validation/18-finish-retry-error.png` | `FINISH_FAILED_RETRYABLE_UI` | A retryable terminal-finish failure keeps the recovery action. |
| `product-validation/19-report-detail-error.png` | `REPORT_DETAIL_ERROR` | Detail-load failure does not expose internal diagnostics. |

`PENDING` and `PROCESSING` intentionally share capture 13 because they share one
user-visible waiting presentation. Seen/duplicate outcomes have no distinct visual
design. `SKIPPED` and `TIMED_OUT` are covered through their resulting visible state
rather than artificial status-only screenshots.

## Legacy route and modal inventory

| Captures | Coverage |
| --- | --- |
| `20`–`29` | Home, entry, boutique, showroom, friendship, and not-found routes, split by presentation suitability |
| `30`–`48` | All 19 registered settings, alert, user, entry, mission, boutique, privacy, showroom, and common modal steps under `product-validation/` |
| `49`–`53` | Authentication, login, signup, nickname, and onboarding routes, with the normal landing state under `product-intro/` |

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
