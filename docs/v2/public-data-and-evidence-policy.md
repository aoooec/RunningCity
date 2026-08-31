# RunningCity Public Data and Evidence Policy

Status: draft; not yet enforced, and the current baseline is not compliant
Applies to: issues and comments, pull requests, commits and history, CI logs and artifacts, release attachments, application and client logs, screenshots and recordings, fixtures, evaluation datasets, experiment results, documentation, and release evidence
Follow-up guard work: planned separately; not included in this commit and not yet enforced

This document alone does not complete enforcement. Completion also requires applying the checks to the approved issue templates and verifying them with the project scanner.

## 1. Purpose

RunningCity processes running records that can contain precise location, timestamps, heart-rate measurements, user preferences, and free-text reflection. V2 also sends structured context to an AI provider. A useful bug report or evaluation result must not expose the underlying person or provider payload.

This policy defines the minimum public-data boundary for V2. An artifact that does not satisfy this policy is not ready to publish, even if it is technically useful.

This policy is a project engineering control. It is not legal advice, a privacy certification, or a replacement for an operational privacy program.

## 2. Core rules

1. Public evidence uses synthetic fixtures by default.
2. Real user running data is not published in the first V2 slice.
3. Removing a name is not sufficient de-identification when a route, timestamp, heart-rate trace, free-text note, or stable identifier remains.
4. Runtime logs use an allowlist of operational fields; they do not log request or response bodies.
5. AI prompts, provider responses, and provider error bodies are payloads, not logs.
6. Every public evidence artifact must identify its source, versions, sanitization status, and reproduction boundary.
7. Secrets are rotated when exposed; merely deleting the visible text is not remediation.
8. This policy does not approve publication of real user data. Real data remains denied until a separate review and explicit publication decision are completed.

## 3. Data classification

### 3.1 Prohibited public content and runtime payload logging

Secrets, restricted internal context, production dumps, and unlicensed third-party material in this list are prohibited regardless of presentation. The personal and running-data bullets apply to real, production-derived, or unclassified values. A manifest-approved synthetic fixture may contain sensitive-shaped test fields only under Sections 3.3 and 5. None of these values may be captured as payload fields in application logs; the only restricted runtime identifier exceptions are defined in Section 4.1.

- API keys, access tokens, refresh tokens, cookies, credentials, private certificates, or secret-bearing URLs;
- names, email addresses, phone numbers, account handles, or other direct identifiers;
- production user, device, watch, run-session, external-request, or provider-request identifiers;
- exact GPS coordinates, route geometry, map pins, home or workplace location, or raw location time series;
- raw heart-rate or cadence samples, resting or average heart rate, or other person-specific health-related measurements;
- a real user's distance, duration, pace, cadence, steps, calories, elevation, effort, satisfaction, fitness level, or profile goal, even when presented as a single summary row;
- exact personal run timestamps;
- raw location metadata such as altitude, speed, bearing, accuracy, or device-provided location source;
- derived metric-check payloads that reproduce reported and calculated personal values;
- user reflection notes or other free text supplied by a user;
- instantiated system or user prompts, serialized provider requests containing actual or restricted values, raw provider responses, or raw provider error bodies;
- personalized stored AI reports, proposals, or reasons when they were generated from real user context;
- device/client secrets, idempotency material tied to a production operation, or secret-bearing identifiers;
- production database dumps, backups, message payloads, or crash dumps;
- local filesystem paths that reveal a developer name, private workspace, or private document structure;
- private work logs, employment materials, application strategy, or personal contribution narratives;
- third-party data or media without confirmed publication rights.

Hashing a stable user or session identifier does not automatically make it safe. A stable pseudonym can still connect multiple records and should not be published unless the artifact has a documented need and separate approval.

### 3.2 Conditional internal evidence

The following may be retained in a restricted internal artifact when needed for debugging, but are not public by default:

- a minimized provider payload or response;
- an exact error body;
- a real run summary;
- a cropped route or map;
- a real-user screenshot;
- stable pseudonymous identifiers;
- de-identified aggregates derived from real users.

The artifact must have an owner, access boundary, retention period, and deletion method. Moving it to a public repository requires a separate review of consent, source, license, re-identification risk, and the minimum fields required. The first V2 public evidence set does not rely on this exception.

### 3.3 Allowed public evidence

The following are public-safe when they contain no prohibited field:

- synthetic users, runs, obviously non-real routes, reflections, and provider outputs clearly labeled as synthetic;
- schema and state names, reason codes, and version identifiers;
- aggregate test counts and pass/fail results from synthetic fixtures;
- latency, token, cost, retry, and error-class metrics that cannot be linked to a person or payload;
- correlation IDs generated only for a synthetic test execution and not derived from a stable user or session identifier;
- sanitized screenshots generated from synthetic accounts and locations;
- architecture diagrams and state flows without credentials, private hosts, or local paths;
- deterministic mock-provider requests and responses created specifically for tests;
- source code snippets that contain no secret, personal payload, or private endpoint.

Static names and real values are different classes of evidence. A public schema may contain names such as `heart_rate`, `reflection`, or `target_distance`, and a source-controlled prompt template may contain placeholders. A populated record or instantiated prompt containing a person's values remains prohibited.

## 4. Runtime logging contract

### 4.1 Allowlisted fields

Runtime logs may contain only fields required to operate and diagnose the state machine, for example:

- a short-lived random operation correlation ID generated by the application and not derived from a user, device, run session, or external request ID;
- a random internal AI job ID generated by the application and not derived from a user, device, run session, or external request ID;
- component and operation name;
- job state transition;
- attempt number and next-at timestamp;
- stable internal error or reason code;
- retryable/final classification;
- queue wait and provider-call duration;
- provider adapter, model, prompt, policy, schema, and evaluator version;
- exception class after the message and nested payload have been sanitized.

Restricted operational logs may retain the short-lived operation correlation ID and random internal AI job ID above when access, retention, and deletion are defined. User, device, watch, run-session, external-request, and provider-request identifiers remain forbidden. Every public log sample uses synthetic test-run identifiers.

This runtime contract must be enforced at every backend or client site that captures a prohibited prompt, provider payload, reflection, location, heart-rate, preference, or personal running value. Any changed path must not introduce a new violation. Redesigning unrelated legacy logs that do not capture prohibited content is outside this policy's first enforcement slice.

### 4.2 Forbidden logging patterns

Do not log:

- serialized request or response objects;
- complete AI prompts or message arrays;
- provider response content or raw error body;
- reflection note text;
- GPS, route, or heart-rate values;
- profile preference values tied to a user;
- authorization headers or configuration values;
- stable user identifiers;
- exception messages that embed any of the above.

Provider failures are mapped to an allowlisted class and reason code before logging. For example, log `PROVIDER_RATE_LIMIT` and the HTTP status category rather than the provider body.

### 4.3 Current-baseline non-compliance

A baseline audit found payload-level logging in backend and client paths, including instantiated AI/provider content, stable identifiers, and location, workout, and heart-rate values. Exact vulnerable paths and reproduction details remain restricted until the relevant fixes are in place. Adjacent storage and access-control findings are tracked separately and are not silently expanded into this logging-policy issue.

Every identified prohibited payload-logging site must be removed, gated, or replaced with allowlisted synthetic diagnostics and regression-tested before V2 evidence or observability is considered compliant. The remediation work owns removal and negative log-capture tests; later observability work may add only the allowlisted fields in this policy.

This note records a known baseline gap. It does not claim that remediation or a repository-wide logging and security redesign is complete.

## 5. Synthetic fixture contract

Every public fixture must:

- be generated or hand-authored for testing rather than copied from a real person;
- use obviously synthetic identifiers and locations;
- avoid a route that traces a real home, workplace, or habitual path;
- state that every value is synthetic and record its generator or hand-authored origin;
- include only fields required by the scenario;
- use deterministic timestamps or a documented clock fixture;
- define units and schema version;
- avoid realistic free text copied from a user;
- for a positive case, remain valid under the same schema and validator used by the product;
- for a rejection case, declare the expected validation error and reason code in its manifest.

A transformed or derived artifact whose source is real user data remains restricted under Section 3.2. It is not a public fixture for the first V2 slice.

Synthetic does not mean arbitrary. Boundary and failure fixtures should be deliberately constructed to exercise missing metrics, inconsistent summaries, unsupported conditions, malformed AI output, duplicate requests, retries, and restart recovery.

## 6. Evaluation dataset and result contract

An evaluation artifact must record:

- dataset name and version;
- source and whether every row is synthetic;
- dataset checksum;
- scenario labels and expected contract or safety outcome;
- adapter, provider, model, prompt, schema, policy, validator, and grader versions;
- inference parameters, seed when supported, repetition count, and execution environment;
- success criteria fixed before the result is run;
- aggregate result, uncertainty, and known limitations;
- location of sanitized machine-readable results;
- retention and deletion policy for any restricted raw output.

The public result must not include full prompts or unrestricted model output when they contain personal or provider-sensitive content. Use a synthetic case ID, contract fields, reason codes, and a short sanitized excerpt only when it is necessary to understand the failure.

Deterministic contract and safety violations are reported separately from qualitative coaching quality. A passing aggregate score cannot excuse an unsupported metric, out-of-range target, fabricated evidence, or medical claim that the validator was required to block.

## 7. Public evidence manifest

Every baseline, evaluation, fault-injection, or usability artifact must include a manifest with:

- artifact ID, kind, generation time, and related issue or pull request;
- exact commit and execution environment;
- data class and origin;
- synthetic generator and seed, when applicable;
- dataset and schema version and checksum;
- source and redistribution license for third-party inputs;
- scenario parameters, inclusion and exclusion rules, sample size, and repetitions;
- provider, adapter, model, prompt, policy, validator, evaluator, dataset, and grader versions as applicable;
- metric name, unit, calculation, and success threshold fixed before execution;
- sanitized raw-result relative path and checksum, or `WITHHELD` with the reason publication is unsafe;
- all outcomes, including failures, rather than a selected subset;
- a distinction between target, hypothesis, historical observation, and newly measured result;
- limitations, uncertainty, and unverified hardware or provider boundaries;
- automated scan result, manual reviewer, review time, and sanitization method;
- retention and deletion rule for any restricted source artifact.

A manifest is not its own approval. Any review finding that becomes publishable must also have a detached attestation bound to the exact manifest checksum and review fields. The attestation must be verified by a protected CI or maintainer-controlled trust source that the artifact author cannot select. A locally chosen reviewer name, command-line flag, key, or self-signed result is test evidence only and does not authorize publication.

`WITHHELD` is preferable to aggressive redaction that leaves a realistic chance of re-identification or secret exposure.

## 8. Artifact-specific requirements

### 8.1 Feature or architecture issue

Include:

- user or system outcome;
- scope and non-goals;
- invariants and acceptance criteria;
- dependencies and compatibility impact;
- verification using synthetic data;
- data fields touched and their classification;
- logging and redaction impact.

Do not paste a real request, database row, prompt, map, or screenshot as context.

### 8.2 Bug report

Include:

- minimal synthetic reproduction;
- expected and actual state or reason code;
- environment and commit;
- sanitized logs containing allowlisted fields only;
- an automated regression test when practical, or a reproducible alternative and explanation.

Do not attach an unreviewed crash dump, console export, network archive, database export, or provider body.

### 8.3 Experiment or evaluation

Include:

- hypothesis or baseline question;
- commit and environment;
- synthetic dataset version and checksum;
- adapter/provider/model/prompt/policy/grader versions;
- parameters and repetition count;
- success criteria set before execution;
- sanitized machine-readable result and summary;
- limitations and next decision.
- public evidence manifest and review result.

### 8.4 Pull request

The pull request must state:

- whether it changes collection, storage, prompt input, logging, screenshots, or public evidence;
- which synthetic fixtures and tests verify the change;
- whether new fields have retention, deletion, and redaction semantics;
- whether a secret and personal-data scan passed;
- whether documentation and state diagrams remain accurate.

### 8.5 Screenshot or video

Before publication:

- use a synthetic account and synthetic run;
- never show a real route, coordinate, map label, or address. When route behavior itself is required evidence, use an obviously synthetic non-real route and hide identifying coordinates and labels; otherwise abstract or crop the map;
- crop browser address bars, terminal usernames, local paths, environment variables, and unrelated applications;
- inspect every frame of a video, not only the thumbnail;
- confirm that metadata and filename do not identify a person or private workspace.

### 8.6 Bounded usability study

Before collecting participant evidence:

- record the recruitment source, task, consent boundary, and fields collected;
- use a synthetic account and synthetic running data;
- assign an ephemeral study ID that is not reused outside the study;
- keep raw recordings, screenshots, and direct quotations restricted unless separate publication consent explicitly covers them;
- publish only paraphrased themes and aggregate counts that do not identify a participant;
- state the small-sample and re-identification limitations;
- define retention, deletion, and withdrawal handling before collection.

## 9. Required issue-template checklist

Copy this common block into the feature, bug, and experiment issue templates. Each template then adds only the applicable requirements from Section 8. Pull-request review follows Section 8.4 through the contribution checklist until a separate pull-request template is approved.

```markdown
### Public data and evidence check

- [ ] This artifact contains no key, token, credential, cookie, or private endpoint.
- [ ] Reproduction data is synthetic; no real GPS, route, heart-rate trace, reflection, or user preference is included.
- [ ] Logs contain allowlisted operational fields only and no request, response, prompt, or provider error body.
- [ ] Any external dataset, media, or source has a documented publication license; otherwise no external input is included.
- [ ] Machine-readable results were scanned for secrets, identifiers, local paths, and prohibited fields.
- [ ] Any planned public evidence links its manifest and recorded review decision.
```

The first four common items block publication of the issue itself. The last two block result attachment or issue closure. Template-specific conditional items are shown only when that artifact type needs them, rather than requiring a reviewer to approve unrelated `N/A` entries.

## 10. Pre-publication review procedure

1. Replace real inputs with the smallest synthetic fixture that reproduces the behavior.
2. Remove fields that are not required to understand or reproduce the result.
3. Run automated scans for credentials, tokens, private keys, stable identifiers, coordinate patterns, and local absolute paths across the current tree, diff, commit history, issue or pull-request text, CI output, and release artifacts.
4. Review logs, JSON, CSV, screenshots, videos, PDFs, archives, attachments, and embedded metadata manually.
5. Verify source, consent, and license for every external artifact.
6. Verify that measured results are separated from goals, historical observations, and unverified claims.
7. Record the artifact version or checksum and the reviewer decision.

Automated scanning is a backstop, not proof that an artifact is safe.

## 11. Private reporting

Do not open a public issue when a reproduction requires a secret, real user data, an unredacted provider payload, or a vulnerable access path. Use a documented private security or maintainer reporting route only when one is actually configured.

Until that route exists, stop the public report and ask a maintainer to establish one without including the sensitive value. Configuring and documenting the route is a separate enforcement prerequisite; this draft does not claim that it already exists.

## 12. Response to a policy violation

When a prohibited field is found:

1. stop publication or distribution immediately;
2. remove access to the affected issue attachment, artifact, log export, or release when possible;
3. rotate or revoke any exposed secret before relying on deletion;
4. identify copies in CI logs, caches, release assets, branches, and local exports;
5. preserve only a minimal incident record that does not repeat the exposed value;
6. replace the artifact with a synthetic or properly sanitized version;
7. re-run automated and manual review;
8. mark an inaccurate public result as corrected or superseded and link the replacement instead of silently rewriting the evidence;
9. document the cause and add a regression control.

If sensitive content entered repository history, ordinary file deletion is not sufficient. Coordinate history cleanup and downstream-copy review, while treating secret rotation and access revocation as the immediate control.

Publication resumes only after secrets are rotated when applicable, affected surfaces and copies are reviewed, replacement artifacts pass automated and manual checks, and a reviewer records the release decision.

## 13. Policy verification cases

Enforcement requires the policy and scanner to be tested with canaries that include:

- a fake API key and authorization header;
- synthetic GPS coordinates and route geometry;
- synthetic raw and average heart-rate values;
- a synthetic reflection note and profile goal;
- an instantiated prompt and provider error echo;
- a local absolute path in text and screenshot metadata;
- an unsafe model output and a sanitized replacement;
- a target value incorrectly labeled as a measured result.

Secret, credential, and private-path canaries are hard-block cases. Sensitive-shaped GPS, heart-rate, reflection, and prompt fields trigger classification and provenance review because a scanner cannot determine whether a value represents a real person. An approved synthetic fixture may pass only when its manifest proves synthetic origin; a real-derived or unclassified artifact remains blocked. Unsafe model output must produce the declared validator reason, while its sanitized synthetic result may remain publishable.

## 14. Ownership and enforcement

- The artifact author is responsible for initial classification and sanitization.
- The reviewer verifies the checklist and can block publication.
- Runtime logging changes must include a regression test proving prohibited content is absent.
- Evaluation owners retain dataset provenance, checksum, and version records.
- Any contributor may stop publication when the data boundary is uncertain.

No issue, pull request, result, screenshot, or release evidence is exempt because it is temporary or generated automatically.
