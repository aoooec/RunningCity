# RunningCity – 러닝 RPG 플랫폼

> `2025-team-project` 태그까지가 2025년 6인 팀 프로젝트 당시 코드이고, 그 뒤 커밋은 2026년 12월에 개인적으로 백엔드를 개선한 내용입니다([5. 2026-12 백엔드 후속 점검](#5-2026-12-백엔드-후속-점검)).

## 1. 서비스 소개

RunningCity는 실제로 달린 기록으로 캐릭터를 키우는 러닝 앱입니다. 워치가 달리는 동안 GPS·심박·페이스를 재고, 달린 만큼 경험치와 재화가 쌓입니다.

- 워치로 GPS·심박·페이스를 측정합니다.
- 달리면 경험치와 재화를 얻고 레벨이 오릅니다.
- 재화로 상점과 가챠에서 아이템을 얻어 캐릭터를 꾸밉니다.
- 잠입 모드에서는 매일 바뀌는 지역의 코스를 달립니다.
- 쇼룸에서 내 캐릭터를 전시하고 친구와 다른 사용자의 캐릭터를 봅니다.
- 달린 경로를 지도에서 확인하고 AI 리포트를 받습니다.
- 일일·주간 퀘스트를 달성하면 보상을 받습니다.

---

## 2. 기능 소개

> 아래 화면은 2026년 12월에 로컬에서 예시 데이터로 다시 촬영했습니다.

### 1) 메인 화면 – 워치 연동하기
워치를 감지해 연동하고, 워치가 잰 GPS·심박 데이터를 앱으로 전달합니다.  
연동 상태는 화면에서 확인할 수 있습니다.

<img src="./asset/Adobe%20Express%20-%201.%EC%9B%8C%EC%B9%98%20%EC%97%B0%EB%8F%99.gif" alt="워치 연동 화면" width="640">

---

### 2) 메인 화면 – "달리기 하기" → 러닝 화면 진입
버튼을 누르면 러닝 화면으로 들어갑니다.  
달리는 동안 거리·페이스·심박·시간을 확인할 수 있습니다.

<img src="./asset/2.%20%EC%97%90%EB%84%88%EC%A7%80%20%EB%AA%A8%EC%9C%BC%EA%B8%B0.gif" alt="러닝 화면" width="640">

---

### 3) 상점 – 아이템 가챠/구매
러닝으로 얻은 재화로 가챠를 돌리거나 상점에서 아이템을 삽니다.  
얻은 아이템으로 캐릭터를 꾸밉니다.

<img src="./asset/3.%20%EB%B6%80%EB%9D%A0%EB%81%84.gif" alt="상점·가챠 화면" width="640">

---

### 4) 잠입 모드 – 공공데이터 기반 러닝 미션
매일 바뀌는 "활성 기지"를 찾아가 달리는 모드입니다.  
기지는 공공데이터에 있는 달리기 좋은 코스이고, 여기서 달리면 경험치와 재화를 추가로 얻습니다.

<img src="./asset/4.%20%EA%B8%B0%EC%A7%80%20%EC%9E%A0%EC%9E%85.gif" alt="잠입 모드 화면" width="640">

---

### 5) 내 사무실 – 캐릭터 꾸미기
가챠와 상점에서 얻은 아이템으로 캐릭터를 꾸미는 공간입니다.  
꾸민 캐릭터는 다른 사용자에게 공개할 수 있습니다.

<img src="./asset/5.%20%EB%82%B4%20%EC%82%AC%EB%AC%B4%EC%8B%A4%20%EC%98%B7.gif" alt="내 사무실 화면" width="640">

---

### 6) 친구 쇼룸 – 친구/랜덤 유저 캐릭터 구경
친구가 꾸민 캐릭터를 볼 수 있습니다.  
친구가 아닌 사용자는 무작위로 나옵니다.  
내 캐릭터도 쇼룸에 전시됩니다.

<img src="./asset/6.%20%EC%B9%9C%EA%B5%AC%20%EC%87%BC%EB%A3%B8.gif" alt="친구 쇼룸 화면" width="640">

---

### 7) 기록 – 달리기 기록 & AI 러닝 리포트
월별 달력에서 달린 날짜를 확인합니다.  
기록 목록에서 상세로 들어가면 달린 경로가 지도 위에 선으로 표시됩니다.  
AI 리포트가 그날 러닝을 분석해 줍니다.

<img src="./asset/7.%EA%B8%B0%EB%A1%9D.gif" alt="기록·AI 리포트 화면" width="640">

---

### 그 외 기능

- 온보딩에서 워치를 연동하고 심박을 잴 수 있습니다.
- 일일·주간 퀘스트로 재화와 경험치를 얻습니다.
- 친구 탭에서 친구 목록과 랭킹을 보고 요청을 보내거나 수락합니다.
- 알림 탭에서 친구 요청을 확인합니다.

---

## 3. 서비스 아키텍처 & 기술 스택

### 서비스 아키텍처

달린 기록이 보상이 되고, 보상이 캐릭터와 쇼룸으로 이어지는 흐름입니다.

<img src="./asset/architecture-service.png" alt="RunningCity 서비스 아키텍처" width="520">

### 기술 아키텍처

<img src="./asset/architecture-tech.png" alt="RunningCity 기술 아키텍처" width="820">

- **워치 → 폰 → 웹뷰**: Wear OS 앱이 달리는 동안 심박·위치·페이스를 재서 Wearable Data Layer로 폰에 보냅니다. 폰의 Android 앱은 React 웹앱을 WebView로 띄우고, 웹앱은 `window.Android` 브리지로 러닝 시작·정지와 워치 연동을 요청합니다.
- **Nginx**: 프런트 정적 파일과 상점 아이템 이미지(`/store-assets/`)를 내려 주고 `/api/`를 백엔드로 넘깁니다.
- **백엔드**: Spring Boot 애플리케이션 하나입니다. 패키지는 기능별로 나뉩니다(`auth`, `onboarding`, `user`, `run`, `gps`, `entry`, `mission`, `boutique`, `showroom`, `friendship`, `report`).
- **데이터**: PostgreSQL에 사용자·러닝 기록·미션·아이템을 저장합니다. Redis는 가챠 확률표와 아이템 목록 캐시(10분)에 씁니다.
- **AI 리포트**: 러닝 기록을 OpenAI API에 보내 분석 문장을 받습니다. 요청을 붙잡지 않도록 비동기로 처리합니다.
- **배포**: 프로젝트 당시 GitLab CI가 `develop` 브랜치 변경을 서버의 Docker Compose에 반영했습니다. 프런트는 릴리스 폴더를 새로 만들고 링크를 바꾸는 방식입니다([.gitlab-ci.yml](.gitlab-ci.yml), [deploy/](deploy/)).

프로젝트 당시 발표 자료에 쓴 그림은 [Document/기술 아키텍쳐.png](<./Document/기술 아키텍쳐.png>)에 있습니다. 위 두 그림은 이 저장소의 코드와 배포 설정에 있는 것만 그렸습니다(원본 [architecture-service.d2](./asset/architecture-service.d2), [architecture-tech.d2](./asset/architecture-tech.d2)).

### 기술 스택

| 분류 | 기술 스택 |
|------|-----------|
| **Frontend (Mobile WebView)** | [![My Skills](https://skillicons.dev/icons?i=react,vite,tailwind,ts)](https://skillicons.dev) |
| **Android / Wear OS** | [![My Skills](https://skillicons.dev/icons?i=kotlin,androidstudio)](https://skillicons.dev) |
| **Backend** | [![My Skills](https://skillicons.dev/icons?i=java,spring)](https://skillicons.dev) |
| **DB / Infra** | [![My Skills](https://skillicons.dev/icons?i=postgres,redis,nginx,docker)](https://skillicons.dev) |
| **배포 / DevOps** | [![My Skills](https://skillicons.dev/icons?i=gitlab,docker)](https://skillicons.dev) |
| **Frontend Monitoring** | Firebase |
| **협업** | [![My Skills](https://skillicons.dev/icons?i=gitlab,notion,figma,jira)](https://skillicons.dev) |

---

## 4. 팀원 소개
| 문지후 | 강설민 | 유아름 | 이유리 | 정민주 | 김준서 |
|:---:|:---:|:---:|:---:|:---:|:---:|
| ![alt text](./asset/문지후-3.png) | ![alt text](./asset/강설민.png) |![alt text](./asset/유아름.png) | ![alt text](./asset/이유리.png) | ![alt text](./asset/정민주.png) | ![alt text](./asset/김준서.png) |
| **Frontend  Backend** | **Frontend  Backend** | **Infra  Frontend / Backend** | **Frontend  Backend** | **Frontend  Backend** | **Frontend  Backend** |

---

## 5. 2026-12 백엔드 후속 점검

프로젝트가 끝난 뒤 2026년 12월에 백엔드를 로컬에서 다시 재고 고친 기록입니다. `2025-team-project` 태그 이후 코드 커밋 21개에 들어 있습니다.

**범위.** 고친 대상은 2025년 프로젝트 때 팀이 작성한 코드입니다. 아래 수치는 운영 서버가 아니라 노트북 한 대에서 만든 데이터로 잰 값입니다. 운영 중인 서비스의 응답 속도가 이만큼 좋아졌다는 뜻이 아닙니다.

**측정 조건.** Apple M2 16GB, Docker 안의 PostgreSQL 16(PostGIS 이미지, amd64 에뮬레이션), 백엔드 힙 512MB. 사용자 2만 명, 러닝 세션 30만 건, 일일 미션 60만 행을 넣었습니다. 부하는 k6로 60초씩 세 번 걸어 중앙값을 썼습니다. 부하 도구·백엔드·DB가 같은 노트북에서 돌았으므로 절대값보다 같은 조건의 전후 비교로 읽어야 합니다.

### 조회 성능

| 대상 | 원인 | 바꾼 것 | 전 → 후 |
|---|---|---|---|
| 일일 미션 조회 | `(user_id, created_at)`에 인덱스가 없어 요청마다 60만 행을 훑었습니다 | 유니크 제약 추가 | 읽은 블록 6,189 → 3. 응답 중앙값 157 → 13.5ms (동시 10명) |
| 내 사무실·친구 쇼룸 통계 | 합계·최대·평균만 쓰는데 세션 전체를 심박·케이던스 기록(JSONB)까지 객체로 읽었습니다 | DB 집계 쿼리로 변경 | 친구 쇼룸 중앙값 194.6 → 78.5ms. 동시 2명에서 힙 부족으로 멈추던 것이 동시 10명에서 실패 0 |
| 공개 설정 조회 | `user_id`에 인덱스가 없었습니다 | 유니크 제약 추가 | 읽은 블록 128 → 3 |
| 친구 쇼룸 목록 | 친구 한 명마다 SQL 6종을 반복했습니다(N+1) | 종류별로 `IN` 조회 한 번 | 요청당 SQL 122 → 7. 중앙값 56.6 → 19.5ms |

조회 묶음 시나리오(내 사무실·일일 미션·월간 리포트, 동시 10명)의 처리량은 초당 82건에서 231건이 됐습니다.

집계 쿼리로 바꾼 항목은 DB 실행 시간이 줄지 않았습니다(5.2 → 9.2ms). 느린 원인이 쿼리 계획이 아니라 행 2천 개의 JSONB를 꺼내 객체로 만드는 쪽이었습니다.

### 동시 요청·경계에서 틀리던 동작

각 항목은 실패하는 테스트를 먼저 쓰고, 수정 전 코드에서 실패를 확인한 뒤 고쳤습니다.

| 문제 | 수정 전 결과 | 고친 방법 |
|---|---|---|
| 일일·주간 미션의 첫 조회가 겹치면 행이 두 개 생기거나 500 | 부하 측정 중 실제로 발생. 주간은 사용자 10명 모두에서 실패 | `INSERT ... ON CONFLICT DO NOTHING` 뒤 재조회 |
| 보상 수령이 겹치면 보상이 여러 번 적립 | 일일 20명 중 20명, 주간 20명 중 19명 | 조건부 UPDATE(`WHERE claimed = false`)에 성공한 요청만 적립 |
| 수령과 조회가 겹치면 "받음" 표시가 지워짐 | 일일 30명 중 21명 | 바뀐 컬럼만 UPDATE(`@DynamicUpdate`) |
| 요청 도중 자정이 지나면 이틀치 거리가 합쳐짐 | 2km가 5km로 응답 | 하루의 끝을 시작 시각에서 계산. `Clock`을 주입해 테스트에서 시각 지정 |
| 미션이 미터를 km로 취급 | 3,000m가 3,000km로 잡혀 5km 목표 달성 | 합계를 km로 바꾼 뒤 비교 |
| 공개 설정 저장이 겹치면 500 | 사용자 10명 모두에서 실패 | 설정 행을 `SELECT ... FOR UPDATE`로 잠금 |
| 쇼룸의 최고 페이스가 항상 0 | `2025-team-project` 태그의 친구 쇼룸 GIF에 "최고 페이스 0'00""으로 찍혀 있음 | 0보다 큰 페이스의 최솟값. 위 쇼룸 화면에는 값이 표시됨 |

잠금을 넣은 공개 설정 저장은 따로 부하를 걸었습니다(동시 10명). 사용자 4,000명에게 흩어 보내면 잠금이 있을 때와 없을 때의 중앙값이 10.0ms로 같았고, 잠금이 없는 빌드는 회당 3~7건이 실패했습니다.

### 남은 것

- 인증이 없습니다. 모든 API가 경로의 사용자 ID를 그대로 믿습니다. 프로젝트 전체의 설계 범위라 손대지 않았습니다.
- 글로벌 쇼룸의 무작위 사용자 선택(전체 정렬)은 그대로입니다.
- 보상 수령 경로는 부하를 걸어 보지 않았습니다.
- 동시성 테스트는 사용자 10~30명을 반복해 경합을 유도합니다. 수정 전 코드에서는 매번 실패했지만 반드시 잡는다는 보장은 아닙니다.

### 테스트 실행

프로젝트 당시에는 테스트 코드가 없었습니다. 이번에 12개 클래스 37개를 추가했습니다([Backend/src/test](Backend/src/test/java/com/runningcity)). Testcontainers로 PostgreSQL을 띄우므로 Docker가 실행 중이어야 합니다. JDK 21이 필요합니다.

```bash
cd Backend && sh ./gradlew test
```

스키마 변경 SQL은 [Backend/src/main/resources/perf](Backend/src/main/resources/perf)에 있습니다.
