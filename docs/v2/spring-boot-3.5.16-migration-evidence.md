# Spring Boot 3.5.16 Migration Evidence Receipt

Status: local migration evidence PASS; commit-bound code baseline; not production or publication evidence

Scope: Spring Boot `3.4.9` to `3.5.16` compatibility baseline only

Data class: synthetic local test data and sanitized aggregate results only

## 1. Evidence boundary

This receipt records the observed result of the isolated Spring Boot 3.5.16 migration work. It does not embed application logs, provider payloads, prompts, credentials, personal data, GPS traces, heart-rate values, or private workspace paths. The C7 run completed its built-in raw secret scan and returned `PASS`; this document includes only relative/local paths, synthetic scenario labels, aggregate state, and cryptographic checksums.

The evidence is bound to:

- exact base commit: `4ece426c938a263c464730e7032fb1e4019984c4`;
- final code commit: `b60a1415a740bf51d0701a745a613c412f0c8df5`;
- branch: `codex/runningcity-boot-3.5.16`;
- clean isolated worktree used for execution: `/private/tmp/RunningCity-boot-3.5.16`.

The original `runningcity-v2` checkout remained at the exact base commit with its pre-existing tracked and untracked work in progress untouched. No file from that dirty checkout was copied into this branch, reset, staged, or committed.

## 2. Commits and final diff

### 2.1 Version-only commit

`337014f10b6b564af96c51f06087ccbc8b47ded7 chore(backend): upgrade Spring Boot to 3.5.16`

- `Backend/build.gradle`: Spring Boot plugin `3.4.9` to `3.5.16`.
- The pre-existing missing final newline was normalized.
- No other plugin, dependency declaration, application setting, API, schema, or policy changed.

### 2.2 Compatibility correction

`b60a1415a740bf51d0701a745a613c412f0c8df5 fix(backend): isolate legacy async executor`

- `Backend/src/main/java/com/runningcity/global/config/AsyncConfig.java`;
- `Backend/src/main/java/com/runningcity/report/service/AiReportService.java`;
- `Backend/src/test/java/com/runningcity/global/config/AsyncConfigTest.java`.

The complete base-to-final diff contains four files, `115` insertions, and `3` deletions:

1. `Backend/build.gradle`;
2. `Backend/src/main/java/com/runningcity/global/config/AsyncConfig.java`;
3. `Backend/src/main/java/com/runningcity/report/service/AiReportService.java`;
4. `Backend/src/test/java/com/runningcity/global/config/AsyncConfigTest.java`.

No C7 harness, fake-provider, fixture, outcome order, timeout, lease, backoff, attempt threshold, migration SQL, product API, or business rule changed.

## 3. Reproduced Boot 3.5 executor issue

The first executor-isolation regression failed with `NoSuchBeanDefinitionException` for `applicationTaskExecutor` when `RECOVERY_CONTRACT` was active.

The recovery configuration already supplies `aiProviderCallExecutor`, an `ExecutorService` dedicated to bounded provider calls. Under the observed Boot 3.5 task-execution conditions, the presence of that custom executor prevented a Boot-created application executor from being available under the old expectation. The legacy `AiReportService` still used a bare `@Async`, so its executor selection was not explicit.

The minimum correction was:

- define an `applicationTaskExecutor` with Boot's `ThreadPoolTaskExecutorBuilder`, retaining Boot task-execution property management;
- change the legacy method annotation to `@Async("applicationTaskExecutor")`;
- keep `AiJobWorker` bound to `@Qualifier("aiProviderCallExecutor")`;
- add regressions that start both modes and observe the real executor boundary.

The regression proves:

- the `LEGACY` context starts with `applicationTaskExecutor` and without `aiProviderCallExecutor`;
- the `RECOVERY_CONTRACT` context starts with both executors as distinct objects;
- `AiJobWorker.callExecutor` is the recovery provider executor;
- a real proxied `AiReportService` invocation executes on the configured application executor thread;
- the existing full recovery bean graph and CGLIB transaction proxies continue to start.

No interface proxy, global proxy setting, queue size, retry policy, or dependency was changed.

## 4. Dependency movement

The recorded runtime/test graph moved as follows:

| Component | Boot 3.4.9 baseline | Boot 3.5.16 result |
| --- | --- | --- |
| Spring Boot | `3.4.9` | `3.5.16` |
| Spring Framework | `6.2.10` | `6.2.19` |
| Spring Data JPA | `3.4.9` | `3.5.13` |
| Spring Data Redis | `3.4.9` | `3.5.13` |
| Hibernate ORM | `6.6.26.Final` | `6.6.53.Final` |
| PostgreSQL JDBC | `42.7.7` | `42.7.11` |
| Lettuce | `6.4.2.RELEASE` | `6.6.0.RELEASE` |
| JUnit Jupiter | Boot 3.4-managed | `5.12.2` |
| JUnit Platform Launcher | Boot 3.4-managed | `1.12.2` |

The explicit test JUnit BOM declaration remains `5.10.0`, but dependency insight showed that Boot management consistently selected JUnit Jupiter `5.12.2` and Platform Launcher `1.12.2`. No test-stack conflict was observed, so no failure-unrelated cleanup was made.

No Spring AI or OpenAI official Java SDK dependency was introduced.

## 5. Commands and observed results

Only the results observed on this local worktree are recorded.

### 5.1 Baseline and version-only resolution

- `bash Backend/gradlew -p Backend dependencies --configuration runtimeClasspath --console=plain`
  - Boot 3.4.9 baseline: `PASS`.
  - Boot 3.5.16 version-only state: `PASS`.
- `bash Backend/gradlew -p Backend compileJava test --tests com.runningcity.report.job.config.AiRecoveryConfigurationTest`
  - `PASS` on the version-only state.
- `bash Backend/gradlew -p Backend test`
  - `PASS` on the version-only state.
- `bash Backend/gradlew -p Backend dependencyInsight --configuration testRuntimeClasspath --dependency org.junit.jupiter:junit-jupiter-api --console=plain`
  - `PASS`; selected `5.12.2`.
- `bash Backend/gradlew -p Backend dependencyInsight --configuration testRuntimeClasspath --dependency org.junit.platform:junit-platform-launcher --console=plain`
  - `PASS`; selected `1.12.2`.

### 5.2 Executor failure and regression

- `bash Backend/gradlew -p Backend test --tests com.runningcity.global.config.AsyncConfigTest`
  - Initial result before correction: `FAIL`, missing `applicationTaskExecutor`.
  - Result after the scoped correction: `PASS`.
- `bash Backend/gradlew -p Backend test --tests com.runningcity.global.config.AsyncConfigTest --tests com.runningcity.report.job.config.AiRecoveryConfigurationTest`
  - `PASS`; both application modes and transaction-enabled recovery wiring started.

### 5.3 Database, affected, and full build gates

- `python3 tools/ai_recovery_db_contract.py`
  - `PASS`: disposable PostgreSQL/Flyway contract.
  - V1 through V3 migrations applied.
  - Real database tests covered atomic `SKIP LOCKED` claim, cross-link constraints, mandatory transaction handoff, worker completion, and query behavior.
- `bash Backend/gradlew -p Backend test --rerun-tasks --tests 'com.runningcity.report.job.*' --tests com.runningcity.global.config.AsyncConfigTest --tests com.runningcity.report.service.AiGenerationModeRouterTest --tests com.runningcity.run.service.RunCompletionIsolationTest`
  - `PASS`; all five Gradle tasks executed.
- `python3 -m py_compile tools/ai_recovery_db_contract.py tools/v2_ai_recovery_contract.py tools/v2_ai_recovery_fake_provider.py tests/test_ai_recovery_schema_contract.py tests/test_v2_ai_recovery_contract.py`
  - `PASS`.
- `python3 -W error::ResourceWarning -m unittest tests.test_ai_recovery_schema_contract tests.test_v2_ai_recovery_contract`
  - `PASS`: `16` tests, no `ResourceWarning`.
- `bash Backend/gradlew -p Backend clean build`
  - `PASS`: `9` tasks executed, including `bootJar`, `jar`, all existing Backend tests, and checks.
- `git diff --check 4ece426c938a263c464730e7032fb1e4019984c4..HEAD`
  - `PASS`.

Existing non-fatal build diagnostics were not expanded into migration work:

- Lombok `@Builder` initialization warning in `UserInventoryResponse`;
- unchecked-operation note in `ReportNativeRepository`.

The repository does not contain a comprehensive all-JPQL/all-native-query integration suite. The observed boundary is compile, all existing tests, the real recovery DB contract, application startup, container smoke, and C7.

### 5.4 Jib and container startup

- `bash Backend/gradlew -p Backend jibDockerBuild`
  - `FAIL` on the Apple Silicon host because Jib's default selected platform did not match Docker Engine `linux/arm64`.
- `bash Backend/gradlew -p Backend jibDockerBuild -Djib.from.platforms=linux/arm64`
  - `PASS`; built `local/backend:develop` as `linux/arm64`.
  - Jib selected base-image digest `sha256:7a65df4b22d2de92d4e04056e884f3b9122d70b21e2847fd66084278bd0ce037`.
- Disposable Docker smoke with pinned PostgreSQL, Flyway, and Redis; the Jib image; synthetic environment values; and a dynamically published localhost port:
  - first manual sequence: `FAIL` before application startup because the operator mistyped the pinned Flyway digest;
  - cleanup trap verification: `PASS`, with backend, DB, Redis, and network absent;
  - corrected exact-digest sequence: `PASS`;
  - image platform: `linux/arm64`;
  - backend container state: `running`;
  - `GET /api/v1/actuator/health`: `{"status":"UP"}`;
  - final cleanup verification: `PASS`, with all three containers and network removed.

The corrected smoke used the repository-pinned Flyway digest `sha256:66c0278f4398dd46b84d4108919a015b6ca03657a3d44ff2b349ad0602ace956`. The operator-input failure did not run C7 and did not modify repository content.

## 6. Unchanged C7 result

Before C7, a base-to-final diff confirmed no changes to:

- `tools/v2_ai_recovery_contract.py`;
- `tools/v2_ai_recovery_fake_provider.py`;
- `tests/test_v2_ai_recovery_contract.py`;
- `Backend/src/test/resources/ai-recovery-contract/**`.

All static, affected, full, database, and container pre-run gates were green. The unchanged harness was then run exactly once:

`python3 tools/v2_ai_recovery_contract.py`

Observed result:

```json
{"raw":".evidence/raw/RCV2-AI-RECOVERY-001/20260901T140947Z-5b72dba7","reason":"NONE","status":"PASS"}
```

Manifest identity:

- artifact: `RCV2-AI-RECOVERY-001`;
- run: `20260901T140947Z-5b72dba7`;
- commit: `b60a1415a740bf51d0701a745a613c412f0c8df5`;
- tree inventory SHA-256: `6e91f1e18f61fe70330764df032d6ff4307d7d9e5154a71d00da57923b2deba8`;
- claim boundary: `AT_LEAST_ONCE_BOUNDED_NOT_EXACTLY_ONCE`.

Observed synthetic scenarios:

- restart: `SUCCEEDED`, killed PID `39456`, lease margin `10.433s`, one input/job/report, attempts `LEASE_EXPIRED` then `SUCCEEDED`;
- timeout then success: `SUCCEEDED`, two attempts, one input/job/report;
- blank response: `FAILED_FINAL`, one attempt, zero reports;
- retry exhaustion: `FAILED_FINAL`, three attempts, zero reports;
- permanent failure: `FAILED_FINAL`, one attempt, zero reports;
- provider outcomes remained in the unchanged nine-call order.

Raw artifact checksums:

| File | SHA-256 |
| --- | --- |
| `backend-1.log` | `787ea37db0a17d0ff5862ace480ab0d4d57e9efa99c91c19381d37a299d773ab` |
| `backend-2.log` | `c932df81d51bc80a4f388aa8f93ba055742a8af4b0ee96d86ea16bfe937d766d` |
| `backend-short.log` | `207620836e98e77445b9478513e9a8b97344bbb8563e7eed855c58d8b42687b6` |
| `cleanup-receipt.json` | `8e821092306a71f1d74a2c215f720c31af62b2752a6897bb9e40f40233c2fa96` |
| `provider-state.sqlite` | `89038a77a6ab8e556c04081d78fc201fd0469f8b04b4bdd4e1114724eca5b7dd` |
| `run-manifest.json` | `f92f31a4b0b278e26640a71e3a538580f08161397d6609c37de15b1a33d332a1` |
| `sha256.json` | `4d07182e632145dc8c905ebb5755991f7cd8f5686eb8f30d8d71401c2bc6e1db` |

Cleanup receipt:

- status: `PASS`;
- reason: `NONE`;
- containers removed: `true`;
- network removed: `true`.

The raw directory was finalized mode `0555` and its files mode `0444`.

## 7. Jib ARM residual

Plain `jibDockerBuild` is not portable on the observed ARM Docker engine because the default Jib base-platform selection is `amd64/linux`. The verified local command requires `-Djib.from.platforms=linux/arm64`.

No repository-wide ARM pin was added because that could break an `amd64` CI or deployment target. The configured base image also remains tag-based in `Backend/build.gradle`; the local build recorded the resolved digest above, but no base-image policy change was in scope.

## 8. Allowed claims

- The exact Boot 3.5.16 branch passes the observed local compatibility gates on this machine.
- Both application modes start in the focused contexts.
- Legacy asynchronous report work and recovery provider work use distinct, explicitly verified executors.
- All existing Backend tests and the clean build pass.
- The disposable PostgreSQL/Flyway recovery database contract passes.
- The ARM64 Jib image starts with PostgreSQL and Redis and reports actuator health `UP` under the recorded command boundary.
- The unchanged local C7 harness passes at the final code commit with the manifest's bounded at-least-once claim.
- The prior Boot 3.4.9 C7 result remains separate and was not overwritten.

## 9. Non-claims

This receipt does not claim:

- production compatibility, operational stability, performance, or availability;
- exactly-once provider execution;
- timed-out provider socket closure—the C7 manifest snapshot recorded `connection_closed=0` and `active=1` before cleanup while job-level executor recovery passed;
- a comprehensive all-query regression guarantee;
- return to an upstream open-source support window;
- live-provider or credential-backed behavior;
- public evidence approval or repository publication;
- Spring AI or OpenAI official Java SDK compatibility;
- Boot 4 compatibility;
- completion of Wave 1 or the broader representative milestone.

## 10. Rollback

The migration branch is isolated and unmerged. The lowest-risk rollback is to abandon the worktree and branch after making the raw-retention decision below.

If the commits have been integrated, revert without history rewriting in reverse order:

1. revert `b60a1415a740bf51d0701a745a613c412f0c8df5`;
2. revert `337014f10b6b564af96c51f06087ccbc8b47ded7`.

## 11. Raw retention risk

The machine-readable C7 raw evidence is local-only at:

`/private/tmp/RunningCity-boot-3.5.16/.evidence/raw/RCV2-AI-RECOVERY-001/20260901T140947Z-5b72dba7`

It is ignored by Git and is not included in this documentation commit. `/private/tmp` and the isolated worktree are not durable evidence storage. Removing the worktree, clearing temporary files, or host cleanup can destroy the raw package even though this receipt and its checksums remain in Git history.

Before removing the worktree, the project owner must make a separate, explicit retention decision: either copy the sanitized raw package to an approved durable restricted location and verify these checksums, or intentionally discard it and record that the receipt remains checksum-only evidence. This receipt does not authorize publication or copying to an unreviewed destination.
