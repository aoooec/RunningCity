# RunningCity

RunningCity는 달리기 기록을 다음 행동으로 이어 주는 게임형 러닝 서비스입니다. 사용자는
휴대폰과 웨어러블에서 러닝을 기록하고, 러닝 후 회고와 AI 코칭을 통해 다음 목표를
선택합니다. 달성한 기록은 보상과 캐릭터 성장으로 연결되고, 친구와 서로의 러닝 활동을
나누며 꾸준히 달릴 이유를 만들어 갑니다.

## 핵심 사용자 루프

```mermaid
flowchart LR
    Run[러닝 기록] --> Reflection[러닝 회고]
    Reflection --> Coaching[AI 코칭과 다음 목표 제안]
    Coaching --> Choice{사용자 선택}
    Choice -->|목표 수락| NextRun[다음 러닝]
    Choice -->|기존 목표 유지| NextRun
    Choice -->|제안 거절| History[기록 확인]
    NextRun --> Evaluation[목표 평가]
    Evaluation --> Reward[보상과 성장]
    Evaluation --> Reflection
```

러닝이 끝나면 거리와 시간, 페이스, 심박수, 걸음 수 같은 기록을 저장합니다. 사용자는
체감 난이도와 만족도를 회고로 남기고, AI 코칭에서 러닝 요약과 다음 거리 목표를
확인합니다. 제안된 목표를 수락하거나 기존 목표를 유지할지는 사용자가 직접 결정합니다.
다음 러닝이 끝나면 서버가 같은 기준으로 목표 달성 여부를 평가하고, 그 결과가 기록과
다음 코칭에 이어집니다.

## 핵심 기능

### 러닝과 기록

- 휴대폰·웨어러블 러닝 기록과 일시정지/재개
- 거리, 시간, 페이스, 심박수, 케이던스, 걸음 수와 GPS 경로 저장
- 월별 러닝 이력과 세션별 상세 결과
- 측정되지 않은 값은 별도 상태로 보여 실제 0과 구분

### AI 코칭

- 러닝 후 체감 난이도, 만족도, 메모 또는 건너뛰기 기록
- 러닝 데이터와 회고를 바탕으로 한 요약 리포트
- 이번 달리기와 최근 기록을 바탕으로 한 다음 거리 목표 제안
- 새 목표 수락, 기존 목표 유지, 제안 거절을 사용자가 직접 선택
- 일시적인 처리 실패의 자동 복구와 허용 시점 이후 수동 재시도

### 게임 보상과 캐릭터

- 러닝·미션 완료에 따른 보상, 경험치와 레벨 성장
- 부티크와 가챠를 통한 아이템 획득
- 캐릭터 꾸미기와 개인 쇼룸 구성
- 지역 진입, 일일·주간 미션과 진행 결과

### 소셜

- 친구 검색, 요청과 수락
- 친구 랭킹과 활동 비교
- 친구 쇼룸 방문

## 대표 사용자 화면

| 사용자 여정 | 화면 |
| --- | --- |
| **1. 러닝 준비** — 홈에서 캐릭터의 성장 상태를 보고 새 러닝을 시작합니다. | <img src="./docs/assets/user-journey/01-home.png" width="290" alt="캐릭터와 러닝 시작 버튼이 있는 홈 화면"> |
| **2. 러닝** — 달리는 동안 수집되는 거리와 시간, 페이스를 확인합니다. | <img src="./docs/assets/user-journey/02-running-active.png" width="290" alt="러닝 진행 화면"> |
| **3. 회고** — 체감 난이도와 만족도를 남겨 오늘의 러닝을 돌아봅니다. | <img src="./docs/assets/user-journey/03-reflection.png" width="290" alt="러닝 회고 화면"> |
| **4. 코칭** — 러닝 요약과 다음 거리 목표를 비교하고 새 목표 또는 기존 목표를 선택합니다. | <img src="./docs/assets/user-journey/04-coaching-proposal.png" width="290" alt="AI 코칭과 거리 목표 선택 화면"> |
| **5. 목표 반영** — 사용자가 선택한 목표가 다음 러닝 목표로 적용됩니다. | <img src="./docs/assets/user-journey/05-mission-accepted.png" width="290" alt="선택한 코칭 목표가 반영된 화면"> |
| **6. 다음 러닝 평가** — 측정된 거리로 목표 달성 여부를 확인합니다. | <img src="./docs/assets/user-journey/06-mission-completed.png" width="290" alt="거리 목표 달성 화면"> |
| **7. 기록 탐색** — 월별 목록에서 러닝 결과와 코칭 목표 달성 이력을 다시 확인합니다. | <img src="./docs/assets/user-journey/07-monthly-history.png" width="290" alt="정상 측정값이 있는 월별 러닝 기록 화면"> |
| **8. 캐릭터 성장** — 러닝으로 성장한 캐릭터와 쇼룸을 꾸미며 성취를 이어 갑니다. | <img src="./docs/assets/user-journey/08-showroom.png" width="290" alt="캐릭터와 개인 쇼룸 화면"> |

## 기술적 문제와 해결

| 문제와 원인 | 설계와 해결 | 제품에 준 효과 |
| --- | --- | --- |
| 네트워크 재전송이나 중복 종료 요청이 이미 저장된 러닝 결과를 바꿀 수 있었습니다. | 인증 사용자의 세션 소유권을 서버와 DB에서 함께 확인하고, 완료 시점의 입력 지문으로 최종 결과를 고정했습니다. | 같은 종료 요청은 안전하게 처리되고, 다른 내용의 덮어쓰기와 타인의 세션 접근은 차단됩니다. |
| AI 응답을 HTTP 요청 안에서 기다리면 지연이나 서버 재시작이 러닝 저장까지 붙잡을 수 있었습니다. | 코칭 입력과 작업 상태를 DB에 저장하고 트랜잭션 완료 직후 워커를 깨웁니다. lease와 복구 스케줄러가 중단된 작업을 이어받으며, 제한된 큐와 동시 실행 수가 호출량을 제어합니다. | 러닝 결과는 먼저 안전하게 저장되고, 코칭은 앱을 닫거나 서버가 재시작되어도 이어서 처리됩니다. |
| AI가 기록에 없는 값을 만들거나 실행할 수 없는 목표를 제안할 가능성이 있었습니다. | 코칭에 사용할 지표와 목표 조건을 백엔드 계약으로 제한하고, 계약에 맞는 응답만 다음 목표 제안으로 저장합니다. | 사용자에게 보여 주는 목표가 실제 러닝 기록과 제품 규칙 안에 머뭅니다. |
| GPS가 빠진 러닝을 0km로 다루면 실제 기록과 측정 실패를 구분하기 어려웠습니다. | 거리·경로·페이스를 선택적 측정값으로 보존하고, GPS가 없을 때도 시간·심박수·걸음 수처럼 수집된 기록은 그대로 저장합니다. | 러닝을 잃지 않으면서도 측정되지 않은 값을 실제 0으로 오해하지 않게 됩니다. 거리 목표는 확인 가능한 다음 러닝까지 유지됩니다. |
| 자동 코칭이 활성 목표를 바로 바꾸면 사용자의 선택권이 사라질 수 있었습니다. | 리포트와 목표 제안을 분리하고, 수락·유지·거절을 명시적인 사용자 결정으로 저장합니다. | AI는 선택지를 제안하고, 실제 다음 목표는 사용자가 결정합니다. |

## 아키텍처와 기술 스택

```mermaid
flowchart LR
    Device[Android / Wear] --> WebView[React WebView]
    WebView -->|Bearer access token| API[Spring Boot API]
    API --> Postgres[(PostgreSQL / PostGIS)]
    API --> Redis[(Redis)]

    API --> Input[코칭 입력]
    Input --> Job[(DB 작업 큐)]
    Job --> Worker[Lease 기반 워커]
    Worker --> AI[Spring AI adapter]
    AI --> Guard[구조·도메인·근거 검증]
    Guard --> Mission[사용자 선택과 거리 미션]
```

| 영역 | 기술 | 역할 |
| --- | --- | --- |
| WebView | React 19, TypeScript, Vite, Zustand, TanStack Query | 러닝, 기록, 코칭, 쇼룸과 소셜 화면 |
| Mobile | Android, Wear OS | 센서 데이터 수집과 WebView 연동 |
| Backend | Java 21, Spring Boot 3.5, Spring Security | 인증, 러닝 처리, 미션과 코칭 상태 관리 |
| AI | Spring AI OpenAI 1.1.8 | provider 연동과 구조화 응답 처리 |
| Data | PostgreSQL, PostGIS, Redis, Flyway | 러닝·공간 데이터, 캐시와 스키마 변경 관리 |
| Quality | JUnit, Vitest, Playwright, Docker | 단위·통합·사용자 여정 검증 |

코칭 워커는 provider 동시 실행 수를 기본 2로 제한합니다. 환경변수로 운영 환경에 맞게
조정할 수 있으며, 실행 수와 연결된 bounded queue, backpressure, 분리된 대기/API
timeout, lease, 제한 재시도로 갑작스러운 요청 증가와 중복 처리를 제어합니다.

## 실행 방법

### 준비 사항

- JDK 21
- Node.js와 npm
- Docker와 Docker Compose
- PostgreSQL/PostGIS·Redis 및 외부 연동에 필요한 환경변수

개발용 PostgreSQL/PostGIS와 Redis를 먼저 실행합니다. `deploy/docker-compose.dev.yml`이
참조하는 `DEV_DB_NAME`, `DEV_DB_USER`, `DEV_DB_PASSWORD`,
`DEV_REDIS_PASSWORD`를 셸 환경이나 별도 환경 파일에 설정해야 합니다.

```bash
docker compose -f deploy/docker-compose.dev.yml --profile infra up -d
```

백엔드는 DB·Redis·인증 토큰·AI 연동 환경변수를 준비한 뒤 실행합니다.

```bash
cd Backend
./gradlew bootRun
```

프론트엔드는 기본적으로 `http://localhost:5173`에서 열리고, 개발 서버의 `/api`
요청을 `http://localhost:8080/api/v1`로 전달합니다. 다른 API 주소를 사용할 때는
`VITE_API_ORIGIN`을 지정합니다.

```bash
cd Frontend
npm ci
npm run dev
```

주요 변경을 확인할 때는 각 영역의 테스트와 production build를 실행할 수 있습니다.

```bash
cd Backend
./gradlew test
```

```bash
cd Frontend
npm test
npm run build
```

## 상세 기술 문서

- [제품 방향과 코칭 루프](./docs/v2/product-brief.md)
- [거리 미션 설계 결정](./docs/v2/adr/0017-distance-only-first-completion-scope.md)
- [러닝 종료 인증과 소유권 보호](./docs/v2/finish-owner-auth-correction-evidence.md)
- [러닝 종료 멱등성과 결과 고정](./docs/v2/finish-terminal-idempotency-evidence.md)
- [코칭 상태 조회와 안전한 재시도](./docs/v2/rcv2-23-owner-coaching-status-retry-evidence.md)
- [DB 기반 워커와 재시작 복구](./docs/v2/pd-187-worker-dispatch-evidence.md)
- [Provider concurrency와 evidence_refs 의미](./docs/v2/pd-187-provider-concurrency-default-2-evidence.md)
- [거리 코칭 사용자 여정](./docs/v2/rcv2-43-45-distance-coaching-e2e-evidence.md)
- [WebView 화면 카탈로그](./docs/v2/rcv2-webview-catalog-evidence.md)
