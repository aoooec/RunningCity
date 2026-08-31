---
name: "Feature / Engineering Slice"
about: "Define one reviewable user or system outcome"
title: ""
labels: "type:feature"
assignees: ""
---

<!--
Read ../../docs/v2/public-data-and-evidence-policy.md before adding logs,
fixtures, screenshots, or results. Do not paste a real request, database row,
prompt, map, local path, or private working context into this issue.
If this template is used for documentation or refactoring work, replace the
automatic feature label with the correct type label before publication.
-->

## Problem

<!-- State the observed fact separately from any hypothesis. -->

## Expected outcome

<!-- Describe one reviewable user or system result. -->

## Scope

- [ ]

## Non-goals

-

## Product and domain invariants

<!-- List the rules that must remain true across success and failure paths. -->

## Acceptance criteria

- [ ] Normal path:
- [ ] Failure or boundary path:
- [ ] Compatibility path, when applicable:

## Verification plan

- Automated tests:
- Manual or reproducible scenario:
- Allowlisted logs or metrics:

## Data, logging, and public evidence

- Public issue data: `NO_DATA` / `SYNTHETIC_ONLY`
- Restricted categories touched, by category name only and without a value or link:
- Fields or categories read, stored, or transmitted:
- Logging changes and allowlisted fields:
- Synthetic fixture or reproduction plan:
- Public evidence and manifest plan:

<!-- Restricted evidence may be referenced by classification only. Do not attach it. -->

## Dependencies and compatibility

- Depends on:
- Migration impact:
- Existing-client compatibility impact:

## Decision and alternatives

<!-- Optional. Record the chosen option, rejected alternatives, and trade-offs. -->

## Completion evidence

- PR or commit:
- Test or result:
- Documentation or evidence manifest:

## Public data and evidence gate

### Before publishing this issue

<!-- guard:secret -->
- [ ] This issue contains no key, token, credential, cookie, or private endpoint.
<!-- guard:synthetic-data -->
- [ ] This issue includes no real running data; any reproduction data is synthetic.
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
