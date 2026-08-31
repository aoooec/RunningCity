---
name: "Bug"
about: "Report one reproducible defect using synthetic evidence"
title: ""
labels: "type:bug"
assignees: ""
---

<!--
Read ../../docs/v2/public-data-and-evidence-policy.md before adding evidence.
Do not attach a real request, database row, crash dump, HAR file, provider body,
map, local path, or private working context. Use a synthetic reproduction.
-->

## Actual behavior

## Expected behavior

## Impact and severity

## Environment

- Exact commit:
- Runtime and version:
- Relevant configuration with secrets removed:

## Minimal synthetic reproduction

1.

## Sanitized evidence

- Observed state or reason code:
- Allowlisted log or metric:
- Synthetic fixture version:

## Cause or hypothesis

<!-- Keep this as a hypothesis until evidence confirms it. -->

## Acceptance criteria

- [ ] A regression test reproduces the defect before the fix when practical.
- [ ] The same regression test, or the documented reproducible alternative, passes after the fix.
- [ ] Related regression paths remain compatible.
- [ ] If automation is not practical, a reproducible alternative and the reason are recorded.

## Dependencies

- Depends on:

## Completion evidence

- PR or commit:
- Regression result:
- Documentation or evidence manifest:

## Public data and evidence gate

### Before publishing this issue

<!-- guard:secret -->
- [ ] This issue contains no key, token, credential, cookie, or private endpoint.
<!-- guard:synthetic-data -->
- [ ] This issue includes no real running data; the reproduction is synthetic.
<!-- guard:payload-log -->
- [ ] Any included log uses allowlisted operational fields and contains no request, response, prompt, provider error body, or sensitive exception message.
<!-- guard:license -->
- [ ] Every external dataset, media item, or source has a publication license, or no external input is included.

### Before attaching results or closing

<!-- guard:artifact-scan -->
- [ ] Every machine-readable result passed the public-artifact scanner and manual review required by its type.
<!-- guard:evidence-manifest -->
- [ ] Every planned public evidence artifact links its manifest and recorded review decision.
<!-- guard:visual-evidence -->
- [ ] If a screenshot or video is attached, the policy's visual and metadata review is recorded.
