# RCV2-32D controlled coaching activation manifest

## Decision

RCV2-32D introduces an exclusive, immutable per-session generation lane for
new `NORMAL + PHONE + CREATE_THEN_FINISH` sessions. The server evaluates an
authenticated-user allowlist during session creation. Admission is default
OFF. Existing, unselected, and null-lane sessions remain `LEGACY`; there is no
historical backfill or finish-time selection.

## Lane contract

- A selected session stores `COACHING_V1`, its selection policy version, and
  database selection time in the original session insert.
- The three selection fields are immutable after insert. Null means `LEGACY`.
- `COACHING_V1` is exclusive: it cannot create a legacy async report, a
  `RUN_REPORT_COMPAT` job, or a V1 manual regeneration.
- A direct readiness hook and reconciliation both converge on the same
  transaction that freezes or reuses one immutable coaching input and creates
  or reuses one `RUN_COACHING_V1` job.
- Missing or inconsistent selected state fails closed. It never rewrites the
  lane and never falls back to legacy generation.

## Public and ownership boundary

The V1 manual regeneration endpoint requires the Bearer owner. A missing or
non-owned session is 404. A `LEGACY` owner retains the existing behavior. A
`COACHING_V1` owner receives a stable 409 legacy-disabled response.

The accepted RCV2-23 status/retry contract is unchanged. Before a coaching job
exists, the coaching status resource remains 404 in this slice.

## Runtime boundary

Admission and worker execution are independent default-OFF switches. Enabling
admission can select new sessions without enabling provider execution. The
coaching worker claims only `RUN_COACHING_V1` jobs whose session is immutably
selected; it never claims unrelated `RUN_REPORT_COMPAT` jobs.

Normal rollback disables admission and drains already selected/generated
coaching work. Emergency rollback may additionally pause the worker, leaving
durable jobs unchanged. Neither rollback rewrites selections or creates a
legacy fallback.

## Exclusions

No live provider/key, readiness/result aggregate API, proposal decision or
mission activation, evaluation/client flow, profile-goal synchronization,
deployment, historical backfill, resume, portfolio, cover letter, or PDF
change is included.
