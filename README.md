<div align="center">

# RunningCity

### 달리기를 기록에서 끝내지 않고, 다음 행동과 성장으로 연결하는 러닝 RPG

<img src="./docs/assets/readme/hero-runningcity.png" width="100%" alt="네온 도시를 달리는 RunningCity 캐릭터 대표 이미지">

**Wear OS 러닝 기록 · AI 코칭 · 거리 목표 · 캐릭터 성장 · 소셜 쇼룸**

</div>

## 프로젝트 소개

RunningCity는 휴대폰과 Wear OS에서 수집한 실제 달리기 데이터를 게임 플레이와 연결한
모바일 WebView 서비스입니다. 거리와 시간만 저장하는 기록 앱을 넘어, 러닝으로 경험치와
재화를 얻고 캐릭터를 성장시키며 친구와 성취를 나눌 수 있습니다.

러닝이 끝난 뒤에는 체감 난이도와 만족도를 회고로 남깁니다. AI 코칭은 이번 달리기와
최근 기록을 함께 살펴 다음 거리 목표를 제안하고, 사용자는 새 목표를 수락하거나 현재
목표를 유지합니다. 다음 러닝의 달성 결과는 다시 기록과 코칭으로 이어집니다.

## 핵심 사용자 경험

<img src="./docs/assets/readme/user-loop.svg" width="100%" alt="RunningCity 러닝 기록부터 다음 목표 평가까지의 사용자 루프">

**보는 방법:** 왼쪽에서 오른쪽으로 러닝 기록부터 목표 평가까지 따라간 뒤, 아래쪽
화살표를 따라 다시 첫 단계로 돌아옵니다.

**핵심:** 측정된 러닝 기록이 회고와 AI 코칭의 근거가 되고, 실제 다음 목표는 사용자가
결정합니다. 달성 결과와 누적 기록은 다시 다음 코칭의 입력이 됩니다.

## 핵심 기능

### 1. Wear OS 연동과 실시간 러닝

Wear OS에서 GPS, 심박수, 페이스, 걸음 수와 케이던스를 수집하고 Android 앱으로
전달합니다. 휴대폰의 React WebView는 같은 러닝 세션을 보여 주며 일시정지, 재개와
종료를 제어합니다.

| Wear OS 연결과 데이터 동기화 | 실시간 러닝 화면 |
|:---:|:---:|
| <img src="./asset/Adobe Express - 1.워치 연동.gif" width="280" alt="Wear OS를 연결하고 러닝을 준비하는 화면"> | <img src="./docs/assets/user-journey/02-running-active.png" width="280" alt="거리와 시간 등 러닝 데이터를 표시하는 화면"> |
| 워치를 감지하고 러닝 데이터 수집을 준비합니다. | 달리는 동안 현재 기록과 세션 상태를 확인합니다. |

### 2. 러닝 회고와 AI 코칭

러닝이 끝나면 측정된 기록을 먼저 저장하고, 사용자가 체감 난이도와 만족도를 남기거나
회고를 건너뛸 수 있습니다. AI는 이번 달리기와 최근 기록을 바탕으로 리포트와 다음 거리
목표를 만들며, 기록에 없는 값을 근거로 사용하지 않도록 응답을 검증합니다.

| 러닝 회고 | AI 목표 제안 |
|:---:|:---:|
| <img src="./docs/assets/user-journey/03-reflection.png" width="280" alt="체감 난이도와 만족도를 남기는 러닝 회고 화면"> | <img src="./docs/assets/user-journey/04-coaching-proposal.png" width="280" alt="이번 러닝과 최근 기록을 바탕으로 한 AI 거리 목표 제안 화면"> |
| 숫자 기록만으로 알 수 없는 사용자의 체감 상태를 남깁니다. | 새 목표를 수락하거나 현재 목표를 유지할 수 있습니다. |

| 목표 반영 | 다음 러닝에서 목표 달성 |
|:---:|:---:|
| <img src="./docs/assets/user-journey/05-mission-accepted.png" width="280" alt="선택한 거리 목표가 현재 목표로 반영된 화면"> | <img src="./docs/assets/user-journey/06-mission-completed.png" width="280" alt="다음 러닝에서 거리 목표를 달성한 화면"> |
| 사용자가 선택한 목표만 다음 러닝의 활성 목표가 됩니다. | 완료된 러닝 기록으로 목표 달성 여부를 바로 확인합니다. |

### 3. 월별 기록과 러닝 상세

달력과 월별 목록에서 러닝 날짜, 거리, 시간, 평균 페이스와 코칭 목표 달성 이력을 함께
확인합니다. 상세 화면에서는 심박수, 케이던스, 걸음 수와 GPS 경로까지 한 세션의 결과를
돌아볼 수 있습니다.

| 월별 러닝 이력 | 세션별 기록과 경로 |
|:---:|:---:|
| <img src="./docs/assets/user-journey/07-monthly-history.png" width="280" alt="정상 측정값과 목표 달성 이력을 보여 주는 월별 기록 화면"> | <img src="./asset/7.기록.gif" width="280" alt="월별 기록에서 러닝 상세와 GPS 경로를 확인하는 화면"> |
| 한 달의 러닝 결과와 목표 달성 흐름을 한눈에 확인합니다. | 러닝 상세와 지도 경로를 오가며 기록을 살펴봅니다. |

### 4. 지역 잠입과 게임 보상

공공데이터를 바탕으로 선정한 러닝 지역을 게임 속 기지로 표현했습니다. 지역에 진입해
러닝하거나 일일·주간 미션을 완료하면 경험치와 재화를 획득하고, 홈에서 캐릭터의 성장
상태를 확인할 수 있습니다.

| 지역 잠입 | 러닝 보상과 성장 |
|:---:|:---:|
| <img src="./asset/4. 기지 잠입.gif" width="280" alt="러닝 지역의 기지에 잠입하는 화면"> | <img src="./docs/assets/user-journey/01-home.png" width="280" alt="캐릭터 레벨과 러닝 시작 버튼이 있는 홈 화면"> |
| 달리기 좋은 지역을 탐색하며 게임형 러닝에 참여합니다. | 러닝으로 얻은 경험치와 재화를 캐릭터 성장으로 연결합니다. |

### 5. 부티크와 캐릭터 쇼룸

러닝으로 모은 재화를 사용해 부티크에서 아이템을 구매하거나 가챠로 획득합니다. 보유한
아이템으로 캐릭터를 꾸미고, 개인 쇼룸에 러닝 성과와 함께 전시할 수 있습니다.

| 아이템 획득 | 캐릭터와 개인 쇼룸 |
|:---:|:---:|
| <img src="./asset/3. 부띠끄.gif" width="280" alt="부티크에서 아이템을 구매하거나 획득하는 화면"> | <img src="./docs/assets/user-journey/08-showroom.png" width="280" alt="캐릭터와 러닝 성과를 보여 주는 개인 쇼룸 화면"> |
| 부티크와 가챠를 통해 새로운 꾸미기 아이템을 얻습니다. | 착장, 레벨, 러닝 기록과 태그를 한 공간에 표현합니다. |

### 6. 친구와 성취 공유

친구를 검색하고 요청을 주고받으며, 친구 랭킹과 활동을 비교할 수 있습니다. 친구 또는
다른 러너의 쇼룸을 방문해 캐릭터 스타일과 러닝 성과를 확인합니다.

<div align="center">
  <img src="./asset/6. 친구 쇼룸.gif" width="320" alt="친구와 다른 러너의 캐릭터 쇼룸을 탐색하는 화면">
  <p><sub>친구 쇼룸에서 캐릭터와 러닝 성과를 함께 확인합니다.</sub></p>
</div>

## 기술적 문제와 해결

| 문제와 원인 | 해결 방식 | 제품에 준 효과 |
| --- | --- | --- |
| 네트워크 재전송이나 중복 종료 요청이 이미 저장된 러닝 결과를 바꿀 수 있었습니다. | 인증 사용자의 세션 소유권을 서버와 DB에서 함께 확인하고, 완료 입력의 fingerprint로 최종 결과를 고정했습니다. | 같은 종료 요청은 안전하게 처리하고, 다른 내용의 덮어쓰기와 타인의 세션 접근은 차단합니다. |
| AI 응답을 HTTP 요청 안에서 기다리면 지연이나 서버 재시작이 러닝 저장까지 붙잡을 수 있었습니다. | 코칭 입력과 작업 상태를 DB에 저장하고, 트랜잭션 완료 후 lease 기반 워커가 제한된 동시 실행 수로 처리하도록 분리했습니다. | 러닝 결과는 먼저 저장되고, 앱 종료나 서버 재시작 뒤에도 코칭 작업을 복구할 수 있습니다. |
| AI가 기록에 없는 값을 만들거나 실행할 수 없는 목표를 제안할 가능성이 있었습니다. | 사용할 지표와 목표 조건을 백엔드 계약으로 제한하고, 구조·값·분기·근거를 검증한 결과만 저장했습니다. | 사용자에게 보여 주는 목표가 실제 기록과 제품 규칙 안에 머뭅니다. |
| GPS가 빠진 러닝을 0km로 저장하면 실제 0과 측정 실패를 구분할 수 없었습니다. | 거리·경로·페이스를 선택적 측정값으로 보존하고, 수집된 시간·심박수·걸음 수는 그대로 저장했습니다. | 러닝 기록을 잃지 않으면서 측정되지 않은 값을 실제 0으로 오해하지 않습니다. |
| AI가 활성 목표를 자동으로 교체하면 사용자의 선택권이 사라질 수 있었습니다. | 코칭 리포트와 목표 변경을 분리하고 수락·유지·거절을 명시적인 사용자 결정으로 저장했습니다. | AI는 다음 행동을 제안하되 실제 목표는 사용자가 결정합니다. |

## 서비스 아키텍처

<img src="./docs/assets/readme/architecture.svg" width="100%" alt="Wear OS부터 WebView, Spring Boot, 데이터 저장소와 AI 코칭 파이프라인까지의 RunningCity 아키텍처">

**보는 방법:** 왼쪽의 Wear OS 센서부터 Android와 React WebView를 따라 중앙 API로
이동합니다. 오른쪽 위는 데이터 저장소, 오른쪽 아래는 HTTP 요청과 분리된 AI 코칭
처리 흐름입니다.

**핵심:** 러닝 기록 저장과 AI 응답 대기를 분리했습니다. PostgreSQL의 코칭 작업을
lease 기반 워커가 처리하므로 외부 API가 느리거나 서버가 재시작돼도 사용자 기록과
코칭 진행 상태를 안전하게 이어갈 수 있습니다.

## 기술 스택

| 영역 | 기술 | 역할 |
| --- | --- | --- |
| WebView | React 19, TypeScript, Vite, Zustand, TanStack Query | 러닝, 기록, 코칭, 쇼룸과 소셜 UI |
| Mobile | Kotlin, Android, Wear OS, Wear Data Layer | 센서 데이터 수집과 WebView 연동 |
| Backend | Java 21, Spring Boot 3.5, Spring Security | 인증, 러닝 처리, 미션과 코칭 상태 관리 |
| AI | Spring AI OpenAI 1.1.8 | OpenAI 연동과 구조화 응답 처리 |
| Data | PostgreSQL, PostGIS, Redis, Flyway | 러닝·공간 데이터, 캐시와 스키마 관리 |
| Infra | Docker, Nginx | 로컬 인프라와 서비스 실행 환경 |
| Quality | JUnit, Vitest, Playwright | 단위·통합·사용자 여정 테스트 |

## 팀원 소개

| 문지후 | 강설민 | 유아름 | 이유리 | 정민주 | 김준서 |
|:---:|:---:|:---:|:---:|:---:|:---:|
| <img src="./asset/문지후-3.png" width="110" alt="문지후"> | <img src="./asset/강설민.png" width="110" alt="강설민"> | <img src="./asset/유아름.png" width="110" alt="유아름"> | <img src="./asset/이유리.png" width="110" alt="이유리"> | <img src="./asset/정민주.png" width="110" alt="정민주"> | <img src="./asset/김준서.png" width="110" alt="김준서"> |
| Frontend<br>Backend | Frontend<br>Backend | **Infra**<br>Frontend<br>Backend | Frontend<br>Backend | Frontend<br>Backend | Frontend<br>Backend |

## 로컬 실행

<details>
<summary><strong>개발 환경 실행 방법 보기</strong></summary>

### 준비 사항

- JDK 21
- Node.js와 npm
- Docker와 Docker Compose
- PostgreSQL/PostGIS·Redis 및 외부 연동 환경변수

개발용 데이터베이스와 Redis를 실행합니다.

```bash
docker compose -f deploy/docker-compose.dev.yml --profile infra up -d
```

백엔드를 실행합니다.

```bash
cd Backend
./gradlew bootRun
```

프론트엔드를 실행합니다. 기본 개발 서버의 `/api` 요청은
`http://localhost:8080/api/v1`로 전달됩니다.

```bash
cd Frontend
npm ci
npm run dev
```

</details>
