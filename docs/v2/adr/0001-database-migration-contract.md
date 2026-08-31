# ADR 0001: Use Flyway-managed SQL through a migration-only executor

- Status: Accepted design; implementation and commit-bound verification pending
- Date: 2026-08-27
- Last recorded local-only observation: 2026-08-31
- Decision owner: RCV2-02
- Baseline identity: `master@815649e1d182ea66e8d53e7c46f4fe0ed8659297`

## Decision summary

RunningCity will manage application schema changes as immutable, forward-only SQL migrations recorded by Flyway.

Flyway will run as a pinned migration-only CLI or one-shot container before the backend is replaced. It will not run implicitly when an application instance starts. Local verification, CI, and deployment must invoke the same version- and digest-pinned executor against the same canonical migration directory.

This commit contains only the design decision in this ADR. The remaining 30-path RCV2-02 implementation candidate and its disposable-database and backend-startup results are uncommitted, local-only observations. They cannot be reproduced from this ADR commit and are not commit-bound verification. Protected variables and approval are not installed, no protected CI or deployment execution has occurred, and no operational database has been migrated.

## Context

At the selected V1 baseline:

- Spring Boot is configured with Hibernate DDL generation disabled.
- No Flyway, Liquibase, or project-owned migration ledger is configured.
- the development PostGIS container creates only the PostGIS extension on a new volume;
- the backend deployment replaces the application image and checks health without applying or validating schema changes;
- `Backend/src/main/resources/runningcity.sql` is not an automatically executed Spring schema script;
- the exact committed V1 SQL contains a syntax defect in the `gacha_history.draw_type` definition;
- duplicated legacy schema files can diverge; and
- the local reflection and analysis SQL is uncommitted feature work, not an approved V1 baseline.

Consequently, neither a clean installation nor a data-preserving upgrade has one reproducible source of truth.

## Decision drivers

The selected approach must provide:

1. one ordered schema history and one canonical source;
2. checksums that reject edits to applied migrations;
3. a safe, explicit adoption path for an existing V1 database;
4. deterministic fresh-install and upgrade convergence;
5. fail-fast and transaction behavior on PostgreSQL;
6. a repeatable local, CI, and deployment command;
7. a narrow recovery drill that does not pretend to be a production disaster-recovery guarantee; and
8. separation from the uncommitted reflection and analysis work.

## Detailed contract

### 1. Canonical source and executor

- `Backend/src/main/resources/db/migration/**` will be the only canonical source for application schema versions.
- The executor will be a specifically versioned Flyway CLI or one-shot container, pinned by image digest or equivalent immutable artifact identity.
- The same wrapper and configuration will be used locally, in CI, and in deployment.
- The executor receives migration credentials only for the duration of the schema step. The backend runtime does not need DDL permission merely to start.
- The disposable contract environment uses separate migration and runtime roles. The runtime role must pass the application smoke check but fail an attempted schema change. Applying this role split to a live environment remains outside M0.
- Hibernate remains non-authoritative for schema creation. `ddl-auto=none` remains valid until schema drift is repaired well enough to enable a separate validation-only gate.
- Application-start migration is disabled. A future switch to an isolated job or another invocation mechanism may reuse the same migrations and Flyway history, but it must not create a second schema source.

The complete adoption-and-deployment workflow requires two protected paths.
Routine application deployment verifies an already-current managed database;
an approved database-change path applies a pending version before application
rollout. Their shared order is:

1. confirm database and PostGIS readiness;
2. for legacy adoption, stop routine deployment and complete a separately approved backup, schema fingerprint, role transition, and explicit baseline;
3. if a managed database has a pending version, stop routine application
   deployment and use the separately approved database-change path with backup
   and compatibility evidence;
4. run Flyway migration through the selected path: install the frozen set on an
   empty database, apply an approved pending version, or perform a validated
   no-op on an already-current managed database;
5. run standalone strict validation, compare the normalized schema manifest, and run database smoke checks;
6. only then replace or start the backend.

The uncommitted candidate proposes a future routine interface named
`python3 -B tools/db_migration_deploy.py gate`. This path and command are not
included in or made available by this ADR commit. The planned CLI exposes no
baseline, repair, clean, arbitrary Flyway option, or approved-change override.
It is designed to classify the target as `EMPTY`, `MANAGED`,
`LEGACY_ADOPTION_REQUIRED`, or `INVALID_HISTORY`; the last two states always
block before migration. `EMPTY` installs the frozen migration set. A managed
history must be a non-empty valid prefix of that set, and a managed database
with a pending version stops with
`PENDING_MIGRATION_REQUIRES_APPROVED_DATABASE_CHANGE` before `migrate`; an
already-current managed database reaches only a validated no-op. The separately
approved database-change command/job is intentionally still unimplemented and
is required before RCV2-02 can close. The uncommitted candidate environment
profile is intended to fix the target coordinates and canonical roles, while
the candidate deployment compose overlay is intended to bind the backend to
the same database and `rcv2_runtime` credential. The candidate v4
expected-manifest registry is intended to bind each production version to one exact
migration file, migration checksum, and post-migration schema checksum. A
planned side-effect-free change-plan parser would bind one future pending version and its
pre/post schema to checksum references for backup, restore, and compatibility
evidence, but returns only `BOUND_NOT_APPROVED`. It neither verifies those
artifacts nor supplies authorization, a signature, or an apply path.
The future rendered compose service must also use the promoted stable image
with pulling disabled; the planned CI gate must check this contract before
application replacement. The planned gate must verify runtime DML/sequence
access and actual login, and reject runtime schema
creation, Flyway-history access, migration-role membership, ownership, grant
options, and other schema-mutation authority. Each external command and health
probe has a bounded timeout. The wrapper force-removes only its own named child
after a handled timeout or termination; a pre-existing matching container
blocks with `GATE_CONTAINER_CONFLICT` and requires inspection rather than
automatic deletion. The image-load guard similarly requires a known pre-load
stable tag state and a verified rollback if load mutates it.

### 2. PostGIS ownership

- `deploy/db/init/001_postgis.sql` remains an infrastructure prerequisite for a new PostGIS volume. It is not an application schema version.
- The migration gate must fail before V1 if the required PostgreSQL major version, PostGIS extension, schema, search path, or permissions do not match the declared environment.
- Application migrations must not silently install privileged extensions with `IF NOT EXISTS` and thereby hide a wrongly provisioned target.

The first verification environment remains PostgreSQL 16 with PostGIS 3.5, matching the repository's development image. Support for another version requires a separate compatibility run.

### 3. V1 baseline and version rules

- The fresh baseline will be named `V1__master_815649e_baseline.sql`.
- Its input is the exact committed `Backend/src/main/resources/runningcity.sql` at the baseline commit, not the dirty working-tree copy.
- Only behavior-neutral repairs needed to make that V1 contract executable may be made while extracting V1. Each repair must be listed and regression-tested. The known duplicate comma in `gacha_history` is one such repair.
- Removing the committed `CREATE EXTENSION IF NOT EXISTS postgis` statement from V1 is an approved extraction-boundary repair: the matching PostGIS extension is provisioned first as an infrastructure prerequisite, and V1 plus the manifest gate verify rather than create it.
- The baseline may contain deterministic reference data that was already embedded in the committed V1 schema script. User, demonstration, and course seed data remain separate fixtures and are not silently promoted into schema history.
- Production migrations use monotonically increasing `V...__...sql` versions. A successful migration is immutable. A correction is a new version, never an edit followed by a silent history repair.
- `validateOnMigrate` is enabled. `baselineOnMigrate`, out-of-order execution, mixed transactional execution, and Flyway clean are disabled.
- Re-running at the current version must be a validated no-op. Flyway must reject checksum and version-history mismatches; the separate normalized catalog-manifest gate must reject structural drift that Flyway history alone cannot see.

The migration-contract test may add `V1_1__non_domain_migration_canary.sql` from a test-only location. It must never be packaged as a production migration. Later reflection and analysis versions are owned by RCV2-10 and RCV2-12 and are not assigned by this ADR.

### 4. Fresh database path

Given an empty database created from the pinned PostGIS image:

1. provision and verify the PostGIS prerequisite;
2. execute V1 through the canonical Flyway runner;
3. optionally add the test-only canary through an additional test location;
4. validate Flyway history, normalized schema, constraints, indexes, functions, triggers, JSONB defaults, and SRID rules; and
5. start the backend against the migrated database for a smoke check.

Raw standalone SQL may be checked with `psql -X -v ON_ERROR_STOP=1` as a syntax oracle. That check is not a second migration runner.

### 5. Existing V1 database adoption

Automatic baselining of an arbitrary non-empty database is prohibited.

Only a synthetic, data-bearing database known to reproduce the selected V1 commit may use the M0 adoption path. Its independent bootstrap source and checksum must be recorded; creating it by running V1 and then deleting Flyway history is prohibited.

1. create a logical backup and record non-sensitive sentinel row counts and key digests;
2. compare its normalized schema fingerprint with the approved V1 manifest;
3. refuse adoption if any required object, type, default, constraint, index, function, trigger, PostGIS property, or ownership assumption differs;
4. explicitly register Flyway baseline version `1`, without executing V1 against existing objects;
5. apply the same test-only canary used by the fresh path; and
6. re-check sentinel data, keys, geometry/JSONB values, declared version, and schema manifest.

`baselineOnMigrate` stays false. The one-time baseline command is an audited operation, not a default application property.

### 6. Schema convergence

Fresh and baselined-upgrade databases converge when all of the following match:

- declared Flyway version;
- normalized tables and columns, including type, nullability, defaults, persistence, partition/RLS/replica-identity state, storage, and collation;
- primary, foreign, unique, and check constraints;
- indexes, including GiST and partial definitions plus validity/readiness state;
- application functions, their owners, triggers, and trigger enablement;
- sequence ownership and operational settings;
- an explicit V1 scope guard that refuses RLS policies, user-defined types, views, materialized views, foreign tables, relation rules, and listed unsupported public-schema object classes until a later manifest contract approves them; and
- required extension and SRID expectations.

Flyway history timestamps, generated sequence values, database object identifiers, and fixture row values are not required to be byte-identical. The V1 history row also differs intentionally: a fresh database records an applied SQL migration and an adopted database records an explicit baseline marker. Their current version must match, and every migration after V1 must have the same order, type, success state, and checksum. The comparison tool must normalize these declared differences and unstable metadata rather than ignoring structural differences.

### 7. Failure and recovery

- A migration should use PostgreSQL transactional DDL. Hand-written `BEGIN` and `COMMIT` statements are not placed inside standard Flyway migrations.
- A test-only migration must inject a failure after at least one successful statement. The database must retain the previous version with no partial canary objects or success-history row.
- A change that cannot be transactional, such as a future concurrent index operation, must be isolated in its own migration with an explicit forward-recovery procedure.
- Flyway `repair` is not a general retry or drift-acceptance command. It may be used only after the database state has been inspected and any non-transactional residue has been reconciled.
- The default production strategy is forward fix. The M0 verification plan also requires a synthetic logical backup and restore in a separate disposable database.
- The planned restore drill uses a pre-adoption custom-format `pg_dump` archive. It must restore into a separate disposable PostGIS database with fail-fast, single-transaction behavior where supported, then repeat `fingerprint → explicit baseline version 1 → canary → manifest/version/sentinel verification`. Even when commit-bound verification is later complete, it will prove only the documented synthetic drill, not an operational RPO, RTO, or live-production recovery guarantee.

### 8. Legacy file and WIP disposition

- `exec/runningcity.sql` is a legacy snapshot of the selected committed baseline, not an executable migration source.
- `Backend/src/main/resources/runningcity.sql` is also legacy after V1 extraction. Its current uncommitted reflection and analysis additions must not be overwritten, reset, or copied into V1.
- `Backend/src/main/resources/db/v2/001_coaching_foundation.sql` remains an uncommitted draft. RCV2-10 owns reflection DDL and RCV2-12 owns analysis DDL; each will produce a separate migration after its contract is approved. Profile distance/duration DDL belongs to RCV2-16.
- `Backend/src/main/resources/Entry.sql`, `exec/entry.sql`, and `Backend/src/main/resources/test-data.sql` are seed or fixture inputs. Their execution must be explicit and separate from application schema migration.
- RCV2-02 will mark the legacy files noncanonical and must prove that the runner does not read them. It does not physically remove or rewrite the dirty schema file. Removal, pointer conversion, or generated-snapshot cleanup happens only after RCV2-10 and RCV2-12 have extracted their WIP DDL; it is not an RCV2-02 closure condition.

## Alternatives considered

### Project-owned versioned `psql` runner

Rejected for now. To satisfy this contract it would need to implement a history table, checksum validation, ordering, locking, baseline safety, concurrency behavior, and failed-version recovery. A filename loop with `ON_ERROR_STOP` would not be equivalent.

Revisit only if the supported environments cannot run Flyway. Even then, the replacement must satisfy the same ledger and verification contract.

### Liquibase

Rejected for the first slice. Its modeled changelogs, contexts, and rollback framework are useful for broader cross-database or policy-heavy programs, but add an unnecessary representation layer for this PostgreSQL/PostGIS, SQL-first project.

### Application-start Flyway

Rejected as the canonical executor. It couples DDL with backend restarts, grants schema-change authority to the runtime path, and bypasses the required backup, fingerprint, and post-migration gates in the current deployment flow.

Revisit after a protected deployment gate, immutable target selection, least-privilege roles, and multi-instance rollout behavior are proven. The canonical SQL and Flyway history would remain unchanged.

### Monolithic SQL or Docker entrypoint initialization

Rejected. It can help create a new volume, but provides no safe existing-database adoption, ordered upgrade ledger, or applied checksum. `IF NOT EXISTS` can also hide drift.

### Hibernate schema generation

Rejected. It does not provide the explicit, reviewable, data-preserving migration and recovery evidence required by RCV2-02.

## Consequences

Benefits:

- one schema source and a standard ledger replace divergent manual files;
- existing V1 adoption is explicit and fail-closed;
- checksums and ordering make accidental edits observable;
- migrations can be verified independently of Redis, AI providers, and backend startup; and
- future RCV2-10, RCV2-12, and RCV2-16 changes inherit one testable contract.

Costs:

- the project gains a pinned external executor, schema history table, and wrapper;
- deployment gains an explicit pre-application step;
- the committed V1 script must be repaired and normalized before adoption; and
- backup, fingerprint, parity, and failure tests require a real disposable PostGIS database rather than an in-memory substitute.

## Uncommitted local observations and verification plan

A follow-up verification report and all executable candidate paths remain uncommitted and are not part of this ADR commit. The observations below were recorded from the preserved dirty working tree; they cannot be reproduced from this commit, do not satisfy commit-bound verification, and must be rerun from the eventual implementation commits.

The local-only candidate report records the following disposable synthetic observations:

- clean PostGIS fresh install and Flyway re-run no-op;
- independent `master@815649e` bootstrap, exact fingerprint, explicit baseline version 1, and test-only V1.1 migration;
- normalized fresh/adoption/restore schema parity with frozen expected hashes;
- synthetic sentinel, JSONB, geometry, reference-data, and sequence preservation;
- applied checksum mutation, unexpected future version, and catalog drift rejection;
- transactional failure rollback without partial history or objects;
- custom-format logical backup and separate-database restore; and
- migration-role success plus runtime-role DML success and DDL/`SET ROLE` rejection;
- fail-closed `EMPTY`, unmanaged V1, and invalid/empty Flyway-history classification; and
- the exact routine deployment gate on a managed disposable database, including frozen input, manifest, history, privilege, and runtime-login checks.

A separate uncommitted report records passing backend tests, local contract/guard tests, and a backend startup smoke from the dirty working tree. This ADR does not verify those results. They must not be treated as available commands, clean-commit evidence, protected execution, every-API coverage, or proof that deferred WIP tables have migrations.

## Remaining evidence before RCV2-02 can close

- implement and verify the separate protected `apply-approved-migration`
  command/job, using the same pinned executor and canonical artifacts while
  requiring backup, compatibility evidence, and protected approval before a
  managed pending version can be applied;
- commit and provision the protected CI variables and pinned images, then execute the manual serialized GitLab job to prove the future routine gate actually runs before backend replacement;
- provision the dedicated unprivileged verify runner and ensure the deployment runner does not accept untagged work;
- enable and verify GitLab outdated-deployment prevention and a reviewed `resource_group` process mode; serialization alone does not guarantee newest-first rollout;
- document and drill inspection/recovery for a gate container left by SIGKILL or runner failure before any manual removal and rerun;
- perform the separately approved backup, fingerprint, ownership/role transition, and explicit baseline for any existing non-empty legacy development database; routine CI will not do this;
- protected review of the checksum-bound synthetic evidence bundle under the public-data policy; and
- a clean-clone rerun from the eventual public commit.

Until those remaining results exist, RCV2-02 is not closed. The recorded local-only PASS is not commit-bound evidence, is not a production-readiness claim, and does not authorize an operational migration.

## References

- [Spring Boot 3.4 database initialization](https://docs.spring.io/spring-boot/3.4/how-to/data-initialization.html)
- [Flyway baseline command](https://documentation.red-gate.com/flyway/reference/commands/baseline)
- [Flyway `baselineOnMigrate` safety warning](https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-baseline-on-migrate-setting)
- [Flyway transactions, locking, and schema-change discipline](https://documentation.red-gate.com/flyway/reference/usage/frequently-asked-questions)
- [PostgreSQL `pg_restore`](https://www.postgresql.org/docs/current/app-pgrestore.html)
