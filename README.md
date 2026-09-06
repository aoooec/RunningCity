# RunningCity

RunningCity는 달리기 기록을 게임 경험과 연결하는 모바일 WebView 서비스입니다.
현재 검증 완료 범위는 **거리 기반 러닝 코칭의 한 사이클**입니다. 사용자가 러닝을
끝내고 회고를 남기면, 동결된 기록으로 코칭 결과를 만들고, 제안한 목표를 사용자가
직접 선택하며, 다음 러닝에서 달성 여부를 판정합니다.

> 이 저장소 문서는 구현 및 로컬 결정론적 검증 결과를 설명합니다. 운영 배포,
> 실제 사용자 트래픽, 실기기 검증을 주장하지 않습니다.

## 서비스 전체 개요

RunningCity는 **게임형 동기부여와 기록에 근거한 다음 목표가 필요한 러너**를 위한
서비스입니다. 현재 코드, 기존 UI 자산, WebView 카탈로그에서 확인되는 전체 영역은
다음과 같습니다.

| 영역 | 확인된 경험 |
| --- | --- |
| 러닝과 기록 | 실시간 러닝·일시정지, 측정값 보존, 월별 기록, 상세 기록과 경로 영역 |
| 보상과 성장 | 러닝 보상, 경험치·레벨, 캐릭터 성장 UI |
| 꾸미기 | 부티크·가챠, 캐릭터 꾸미기, 개인·친구 쇼룸 |
| 소셜 | 친구 랭킹, 친구 요청·수락 화면 |
| 기존 미션 | 지역 진입/결과, 일일·주간 미션과 보상 화면 |
| V2 거리 코칭 | 러닝 회고, 검증된 보고·거리 제안, 사용자 결정, 다음 러닝 평가 |

V2는 이 전체 서비스에서 **러닝 종료 → 회고 → 코칭 결과 → 사용자 목표 결정 →
다음 러닝의 거리 평가 → 기록 확인**을 하나의 복구 가능한 피드백 루프로
연결했습니다. 첫 완료 범위는 거리 기준이며, GPS가 없으면 심박·시간·걸음으로
성공을 추정하지 않습니다.

## 검증된 사용자 여정

아래 8장은 Pixel 7 Chromium 프로필과 합성 데이터로 생성한 대표 WebView 화면입니다.
실제 OpenAI 호출, 개인정보, credential은 사용하지 않았고 전부 사람이 확인했습니다.

| 사용자 화면 | 다음 화면 |
| --- | --- |
| <img src="./docs/assets/user-journey/01-auth-landing.png" width="290" alt="인증 시작 화면"><br>**1. 시작** — 로그인 또는 가입으로 진입합니다. | <img src="./docs/assets/user-journey/02-running-active.png" width="290" alt="러닝 진행 화면"><br>**2. 러닝** — 수집된 걸음·페이스·시간·거리만 표시합니다. |
| <img src="./docs/assets/user-journey/03-reflection.png" width="290" alt="러닝 회고 입력 화면"><br>**3. 회고** — 체감 난이도와 만족도를 저장하거나 건너뜁니다. | <img src="./docs/assets/user-journey/04-coaching-proposal.png" width="290" alt="코칭 목표 제안 화면"><br>**4. 제안** — 이 대표 화면은 기존 목표 출처가 없어 수락 또는 거절합니다. 동결된 기존 미션이 입력에 있으면 수락 또는 현재 목표 유지를 선택합니다. |

| 사용자 화면 | 다음 화면 |
| --- | --- |
| <img src="./docs/assets/user-journey/05-mission-accepted.png" width="290" alt="코칭 목표 수락 화면"><br>**5. 결정** — 수락한 목표만 활성 미션이 됩니다. | <img src="./docs/assets/user-journey/06-mission-completed.png" width="290" alt="거리 목표 달성 화면"><br>**6. 평가** — 다음 러닝의 측정 거리로 목표 달성을 판정합니다. |
| <img src="./docs/assets/user-journey/07-no-gps-unverifiable.png" width="290" alt="GPS 누락으로 판정 불가인 화면"><br>**7. GPS 누락** — 거리를 만들지 않고 판정 불가로 남기며 기존 목표를 유지합니다. | <img src="./docs/assets/user-journey/08-monthly-history.png" width="290" alt="측정 누락을 구분하는 월별 기록 화면"><br>**8. 기록** — 측정 0과 측정 안 됨을 구분하고 실제 시간은 보존합니다. |

53개 전체 WebView 상태·경로·모달은 opt-in으로 생성되는
[`output/playwright/.../index.html`](./docs/v2/rcv2-webview-catalog-evidence.md)에
정리되어 있습니다. 전체 PNG 카탈로그는 Git에 넣지 않고 로컬 검수 산출물로만
유지합니다.

## 문제 → 설계 → 결과

| 문제 | 설계 | 검증된 결과 |
| --- | --- | --- |
| 중복 finish나 재전송이 러닝 결과를 바꿀 수 있음 | terminal fingerprint와 owner 조건으로 최종 상태를 고정 | 동일 payload는 200 no-op, 다른 payload는 충돌로 차단 |
| AI 처리 지연·실패가 HTTP 요청과 사용자 기록을 붙잡을 수 있음 | immutable input, DB 작업, after-commit dispatch, lease와 제한 재시도 | 재시작 복구와 중복 결과 방지를 포함한 비동기 처리 |
| GPS가 없을 때 0km나 합성 경로가 실제 기록처럼 보일 수 있음 | 거리·경로·페이스를 nullable 측정값으로 유지 | 러닝은 정상 종료하고 미션은 `UNVERIFIABLE / DISTANCE_MISSING` |
| 자동 코칭이 사용자의 목표를 임의로 바꿀 수 있음 | 보고와 제안을 분리하고 accept/maintain/reject를 명시 | 사용자 결정 전에는 활성 목표가 바뀌지 않음 |
| 처리량 조정이 무제한 호출과 비용 증가로 이어질 수 있음 | provider concurrency 기본 2, 동일 크기 bounded queue, 분리된 대기/API timeout | 환경변수 override를 유지하면서 backpressure·retry·lease 보호장치 보존 |

## 구조

```mermaid
flowchart LR
    Wear[Android / Wear data boundary] --> Web[React WebView]
    Web -->|Bearer JWT| API[Spring Boot API]
    API --> DB[(PostgreSQL / PostGIS)]
    API --> Redis[(Redis)]

    Finish[Run finish] --> Snapshot[Immutable coaching input]
    Snapshot --> Job[(Durable generation job)]
    Job --> Worker[Leased worker]
    Worker --> Adapter[Spring AI provider adapter]
    Adapter --> Validate[Schema · domain · evidence validation]
    Validate --> Decision[Report / proposal decision]
    Decision --> Mission[Active distance mission]
    Mission --> Evaluation[Later-run evaluation]
```

- **Frontend:** React 19, TypeScript, Vite, Zustand, TanStack Query
- **Backend:** Java 21, Spring Boot 3.5, Spring Security resource server,
  Spring AI OpenAI 1.1.8
- **Data:** PostgreSQL/PostGIS, Redis, Flyway migrations
- **Validation:** JUnit, Vitest, Playwright, disposable Docker contract environment

Android/Wear는 데이터 연동 경계로 저장소에 함께 존재하지만, 이 문서의 53개 화면
카탈로그는 승인된 `WEBVIEW` 표면만 대상으로 합니다.

## 신뢰성과 보호장치

- Bearer JWT principal과 요청 `userId`를 일치시키고 session owner 조건을 DB
  predicate까지 전달합니다. 소유자가 아니면 존재 여부를 드러내지 않습니다.
- 완료된 run session은 terminal fingerprint로 고정하며 GPS·심박·cadence 중복과
  재-finish overwrite를 차단합니다.
- 코칭 input은 생성 전에 동결되고 job은 DB가 진실의 원천입니다. commit 이후 즉시
  깨우되 30초 scheduler를 누락·재시작·lease 복구 경로로 유지합니다.
- provider concurrency 기본값은 2이고
  `RUNNINGCITY_COACHING_WORKER_PROVIDER_CONCURRENCY`로 제한 범위 안에서 바꿀 수
  있습니다. 실행 수와 같은 bounded queue, backpressure, queue-start 5초,
  provider attempt 100초, lease 120초, 최대 3회 재시도를 유지합니다.
- 공개 API는 내부 오류와 audit 원문을 숨기고 상태, `retryAllowed`,
  `retryAvailableAt`만 제공합니다. 재시도는 같은 input/job을 원자적으로 되돌릴 수
  있을 때만 허용합니다.
- 코칭 출력은 크기·schema·domain·branch·target·evidence를 fail-closed로
  검증합니다. `evidence_refs`는 각 결과가 의존하는 **주요 근거**이며 모든 문장의
  전수 인용 목록을 뜻하지 않습니다.

## 검증 결과

| 검증 | 결과 |
| --- | --- |
| Backend 전체 테스트 | 341 발견, 231 통과, 환경 조건부 110 skip, 실패 0 |
| PostgreSQL/PostGIS/Flyway 계약 | 103 / 103 통과 |
| Frontend 단위 테스트 | 10 files, 23 / 23 통과 |
| Frontend production build | 통과 |
| 일반 결정론적 coaching journey | 9개 세션, PASS |
| opt-in WebView 카탈로그 | 53 / 53 캡처, PASS |

카탈로그 실행은 synthetic/fake provider만 사용했으며 실제 OpenAI 호출은 0회입니다.
저장소 전체 lint에는 기존 레거시 파일의 기준선 오류가 남아 있어, 변경된 E2E 파일은
별도 targeted lint로 검증했습니다.

## 로컬 검증

필요 도구는 JDK 21, Node.js/npm, Python 3, Docker, Chromium용 Playwright입니다.
의존성을 설치한 뒤 다음 명령으로 좁은 검증부터 실행할 수 있습니다.

```bash
cd Frontend
npm ci
npm test
npm run build
```

```bash
sh Backend/gradlew -p Backend test --no-daemon
```

통합 journey는 격리된 PostgreSQL/PostGIS·Redis 컨테이너와 합성 JWT/provider를
사용합니다. 스크립트에 고정된 Docker image가 로컬에 준비되어 있어야 합니다.

```bash
python3 tools/v2_coaching_journey_contract.py
```

전체 WebView 스크린샷을 명시적으로 생성하려면:

```bash
python3 tools/v2_coaching_journey_contract.py --screenshot-evidence
```

일반 모드는 성공 스크린샷을 만들지 않습니다. opt-in 결과만 무시된
`output/playwright/` 아래에 manifest, HTML index, PNG로 생성됩니다.

## 현재 범위

첫 완료 범위는 거리 미션입니다. 최소 시간 미션, profile-goal 동기화, 활성 코칭
미션 취소, 늦은 회고의 다음 사이클 반영은 별도 정책 결정이 필요한 후속 범위입니다.
GPS가 없으면 다른 지표로 성공을 추정하지 않습니다.

자세한 결정과 검증 근거:

- [Distance-only first completion scope](./docs/v2/adr/0017-distance-only-first-completion-scope.md)
- [Distance-coaching E2E evidence](./docs/v2/rcv2-43-45-distance-coaching-e2e-evidence.md)
- [WebView catalog evidence](./docs/v2/rcv2-webview-catalog-evidence.md)
- [Worker dispatch evidence](./docs/v2/pd-187-worker-dispatch-evidence.md)
- [Provider concurrency default 2 and 1A semantics](./docs/v2/pd-187-provider-concurrency-default-2-evidence.md)
