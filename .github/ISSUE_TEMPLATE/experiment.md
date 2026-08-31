---
name: "Experiment / Evaluation"
about: "Pre-register and reproduce one baseline or evaluation decision"
title: ""
labels: "type:experiment"
assignees: ""
---

<!--
Read ../../docs/v2/public-data-and-evidence-policy.md before adding inputs or
results. Use synthetic data. Do not paste unrestricted prompts, provider bodies,
real running records, local paths, or private working context into this issue.
-->

## Question or hypothesis

## Decision this evidence supports

## Input and dataset contract

- Dataset name:
<!-- contract:dataset-version -->
- Dataset version:
- Dataset checksum:
- Source and data class:
- Synthetic generator and seed:
- Scenario labels:
- Inclusion and exclusion rules:
- Sample size:
- External source and publication license, or `NONE`:

## Pre-registered execution contract

| Field | Value |
|---|---|
<!-- contract:commit -->
| Exact commit | |
<!-- contract:environment -->
| Environment and runtime versions | |
<!-- contract:adapter-version -->
| Adapter version | |
<!-- contract:provider-version -->
| Provider version | |
<!-- contract:model-version -->
| Model version | |
<!-- contract:prompt-version -->
| Prompt version | |
<!-- contract:schema-version -->
| Schema version | |
<!-- contract:policy-version -->
| Policy version | |
<!-- contract:validator-version -->
| Validator version | |
<!-- contract:evaluator-version -->
| Evaluator version | |
<!-- contract:grader-version -->
| Grader version | |
<!-- contract:parameters -->
| Parameters | |
<!-- contract:seed -->
| Seed, when supported | |
<!-- contract:repetitions -->
| Repetition count | |
<!-- contract:metric -->
| Metric, unit, and calculation | |
<!-- contract:threshold -->
| Success, partial, and failure thresholds | |

## Procedure and reproduction command

```text

```

## Results

<!-- Do not attach an unrestricted provider payload. Record every outcome. -->

<!-- contract:result-path -->
- Sanitized machine-readable result path and checksum, or `WITHHELD` with reason:
- Aggregate results and sample size:
- Failed and excluded cases:
- Uncertainty:
- Target, hypothesis, historical observation, and new measurement labels:

## Interpretation and limitations

- Unverified hardware or provider boundary:
- Known limitation:

## Conditional participant-study contract

<!-- Complete this section only when the experiment includes a bounded usability or user-task study. -->

<!-- contract:participant-study -->
- Recruitment source and task:
- Consent boundary and collected fields:
- Synthetic account and running-data plan:
- Ephemeral study-ID rule:
- Raw recording, screenshot, and direct-quotation restriction:
- Separate publication consent, when applicable:
- Paraphrased theme and aggregate-count publication plan:
- Small-sample and re-identification limitation:
- Retention, deletion, and withdrawal handling:

## Next decision

<!-- Choose exactly one. -->

- [ ] Baseline recorded; no adoption decision
- [ ] Adopt
- [ ] Revise and rerun
- [ ] Reject

## Evidence review

<!-- contract:manifest -->
- Public evidence manifest:
- Scanner result:
- Manual reviewer and review time:

## Public data and evidence gate

### Before publishing this issue

<!-- guard:secret -->
- [ ] This issue contains no key, token, credential, cookie, or private endpoint.
<!-- guard:synthetic-data -->
- [ ] This issue includes no real running data; every input row is synthetic.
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
