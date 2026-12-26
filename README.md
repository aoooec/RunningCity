# 🏙️ RunningCity – 러닝 RPG 플랫폼

> 이 저장소는 2025년 6인 팀 프로젝트의 코드 중 공개할 수 있는 부분을 옮긴 사본입니다. 당시 개발과 배포는 GitLab에서 했고, 이 저장소에 push해도 배포되지 않습니다.
> `develop` 브랜치에는 2026년 12월에 백엔드를 로컬에서 다시 점검하며 고친 내용이 들어 있습니다([5. 2026-12 백엔드 후속 점검](#5-2026-12-백엔드-후속-점검)). `master`는 프로젝트 당시 코드 그대로입니다.

## 1. 서비스 소개

도심을 달리고, 경험치를 모으고, 캐릭터를 성장시키는 **러닝 RPG 플랫폼 – RunningCity**  
RunningCity는 워치와 모바일을 연동해 실제 달리기 데이터를 기반으로 게임처럼 즐기는 러닝 서비스이다.

단순한 기록 저장에 머무르지 않고,  
러닝을 통해 **레벨 업**, **아이템 수집**, **쇼룸 꾸미기**, **친구 경쟁**, **AI 리포트 분석**까지 가능하다.

RunningCity는 다음과 같은 핵심 경험을 제공한다.

- 워치 기반 실시간 GPS·심박·페이스 수집
- 달리기를 통한 경험치·재화 획득
- 상점/가챠 기반 캐릭터 꾸미기
- 잠입 미션으로 매일 다른 지역 러닝 플레이
- 쇼룸으로 캐릭터 자랑 및 친구 캐릭터 구경
- GPS 맵 기반 러닝 경로 + AI 분석 리포트 제공
- 일일/주간 퀘스트로 동기 부여

러닝을 하나의 게임 플레이처럼 만드는, 새로운 형태의 러닝 플랫폼이다.

---

## 2. 기능 소개 

> 아래 화면은 2026-12에 `develop` 코드를 로컬에서 띄워 브라우저(모바일 크기)로 다시 촬영한 것입니다. 사용자·러닝 기록·GPS 경로·AI 리포트 문장은 모두 예시 데이터이고, 워치 연동은 안드로이드 앱이 보내는 완료 신호를 촬영 도구가 대신 보냈습니다. 2025년 당시 화면은 `master` 브랜치의 같은 파일에 있습니다.

### 1) 메인 화면 – 워치 연동하기
워치를 자동으로 감지하고 연동하여 실시간 GPS·심박 데이터를 앱으로 전달한다.  
UI에서 연결 상태를 직관적으로 확인할 수 있다.

<img src="./asset/Adobe%20Express%20-%201.%EC%9B%8C%EC%B9%98%20%EC%97%B0%EB%8F%99.gif" alt="워치 연동 화면" width="240">


---

### 2) 메인 화면 – "달리기 하기" → 러닝 화면 진입
버튼 클릭 즉시 실시간 러닝 모드로 진입.  
거리·페이스·심박·시간 등 데이터를 확인하며 달릴 수 있다.

<img src="./asset/2.%20%EC%97%90%EB%84%88%EC%A7%80%20%EB%AA%A8%EC%9C%BC%EA%B8%B0.gif" alt="러닝 화면" width="240">

---

### 3) 상점 – 아이템 가챠/구매
러닝으로 얻는 모든 재화로 가챠를 돌릴 수 있다.  
가챠/상점에서 획득한 장비 아이템으로 캐릭터를 꾸밀 수 있다.

<img src="./asset/3.%20%EB%B6%80%EB%9D%A0%EB%81%84.gif" alt="상점·가챠 화면" width="240">

---

### 4) 잠입 모드 – 공공데이터 기반 러닝 미션
매일 다른 지역의 "활성화된 기지"에 잠입해 달리기를 수행하는 모드.  
달리기 좋은 지역(공공데이터 기반)에서 달리면 추가 경험치/재화를 획득할 수 있다.

<img src="./asset/4.%20%EA%B8%B0%EC%A7%80%20%EC%9E%A0%EC%9E%85.gif" alt="잠입 모드 화면" width="240">

---

### 5) 내 사무실 – 캐릭터 꾸미기 & 자랑 공간
가챠·상점에서 획득한 아이템으로 캐릭터를 꾸미는 개인 공간.  
다른 사용자에게 자신의 캐릭터를 자랑할 수 있다.

<img src="./asset/5.%20%EB%82%B4%20%EC%82%AC%EB%AC%B4%EC%8B%A4%20%EC%98%B7.gif" alt="내 사무실 화면" width="240">

---

### 6) 친구 쇼룸 – 친구/랜덤 유저 캐릭터 구경
친구가 꾸민 캐릭터 확인 가능  
친구가 아닌 유저는 랜덤으로 노출  
내 캐릭터 또한 쇼룸에 전시 가능

<img src="./asset/6.%20%EC%B9%9C%EA%B5%AC%20%EC%87%BC%EB%A3%B8.gif" alt="친구 쇼룸 화면" width="240">

---

### 7) 기록 – 달리기 기록 & AI 러닝 리포트
월별 달력에서 달린 날짜를 한눈에 확인  
러닝 기록 리스트 확인  
상세에서 지도 기반 GPS 경로(폴리라인) 시각화  
AI 리포트 생성 기능으로 내 러닝 패턴 분석 제공

<img src="./asset/7.%EA%B8%B0%EB%A1%9D.gif" alt="기록·AI 리포트 화면" width="240">

---

### 그 외 기능 소개

- 온보딩에서 워치 연동 및 심박 체크 가능  
- 일일 / 주간 퀘스트로 재화·경험치 획득  
- 친구 탭에서 친구 목록, 랭킹, 요청/수락 기능 제공  
- 알림 탭에서 친구 요청 등을 확인 가능  

---

## 3. 서비스 아키텍처 & 기술 스택

### 🧭 아키텍처

<img src="./asset/architecture.png" alt="RunningCity 서비스 아키텍처" width="560">

- **워치 → 폰 → 웹뷰**: Wear OS 앱이 달리는 동안 심박·위치·페이스를 재서 Wearable Data Layer로 폰에 보낸다. 폰의 Android 앱은 React 웹앱을 WebView로 띄우고, 웹앱은 `window.Android` 브리지로 러닝 시작·정지와 워치 연동을 요청한다.
- **Nginx**: 프런트 정적 파일과 상점 아이템 이미지(`/store-assets/`)를 내려 주고 `/api/`를 백엔드로 넘긴다.
- **백엔드**: 한 개의 Spring Boot 애플리케이션이다. 패키지는 기능별로 나뉜다(`auth`, `onboarding`, `user`, `run`, `gps`, `entry`, `mission`, `boutique`, `showroom`, `friendship`, `report`).
- **데이터**: PostgreSQL에 사용자·러닝 기록·미션·아이템을 저장한다. Redis는 가챠 확률표와 아이템 목록 캐시(10분)에 쓴다.
- **AI 리포트**: 러닝 기록을 OpenAI API에 보내 분석 문장을 받는다. 요청을 붙잡지 않도록 비동기로 처리한다.
- **배포**: GitLab CI가 `develop` 브랜치 변경을 서버의 Docker Compose에 반영한다. 프런트는 릴리스 폴더를 새로 만들고 링크를 바꾸는 방식이다([.gitlab-ci.yml](.gitlab-ci.yml), [deploy/](deploy/)).

프로젝트 당시 발표 자료에 쓴 그림은 [Document/기술 아키텍쳐.png](<./Document/기술 아키텍쳐.png>)에 있다. 위 그림은 이 저장소의 코드와 배포 설정에 있는 것만 그렸다(원본 [architecture.dot](./asset/architecture.dot), 벡터 [architecture.svg](./asset/architecture.svg)).

### 🔧 기술 스택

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

프로젝트가 끝난 뒤 2026년 12월에 백엔드를 로컬에서 다시 재고 고친 기록이다. `develop` 브랜치에 코드 커밋 21개로 들어 있다.

**범위.** 고친 대상은 2025년 프로젝트 때 팀이 작성한 코드다. 아래 수치는 운영 서버가 아니라 노트북 한 대에서 만든 데이터로 잰 값이다. 운영 중인 서비스의 응답 속도가 이만큼 좋아졌다는 뜻이 아니다.

**측정 조건.** Apple M2 16GB, Docker 안의 PostgreSQL 16(PostGIS 이미지, amd64 에뮬레이션), 백엔드 힙 512MB. 사용자 2만 명, 러닝 세션 30만 건, 일일 미션 60만 행을 넣었다. 부하는 k6로 60초씩 세 번 걸어 중앙값을 썼다. 부하 도구·백엔드·DB가 같은 노트북에서 돌았으므로 절대값보다 같은 조건의 전후 비교로 읽어야 한다.

### 조회 성능

| 대상 | 원인 | 바꾼 것 | 전 → 후 |
|---|---|---|---|
| 일일 미션 조회 | `(user_id, created_at)`에 인덱스가 없어 요청마다 60만 행을 훑었다 | 유니크 제약 추가 | 읽은 블록 6,189 → 3. 응답 중앙값 157 → 13.5ms (동시 10명) |
| 내 사무실·친구 쇼룸 통계 | 합계·최대·평균만 쓰는데 세션 전체를 심박·케이던스 기록(JSONB)까지 객체로 읽었다 | DB 집계 쿼리로 변경 | 친구 쇼룸 중앙값 194.6 → 78.5ms. 동시 2명에서 힙 부족으로 멈추던 것이 동시 10명에서 실패 0 |
| 공개 설정 조회 | `user_id`에 인덱스가 없었다 | 유니크 제약 추가 | 읽은 블록 128 → 3 |
| 친구 쇼룸 목록 | 친구 한 명마다 SQL 6종을 반복했다(N+1) | 종류별로 `IN` 조회 한 번 | 요청당 SQL 122 → 7. 중앙값 56.6 → 19.5ms |

조회 묶음 시나리오(내 사무실·일일 미션·월간 리포트, 동시 10명)의 처리량은 초당 82건에서 231건이 됐다.

집계 쿼리로 바꾼 항목은 DB 실행 시간이 줄지 않았다(5.2 → 9.2ms). 느린 원인이 쿼리 계획이 아니라 행 2천 개의 JSONB를 꺼내 객체로 만드는 쪽이었다.

### 동시 요청·경계에서 틀리던 동작

각 항목은 실패하는 테스트를 먼저 쓰고, 수정 전 코드에서 실패를 확인한 뒤 고쳤다.

| 문제 | 수정 전 결과 | 고친 방법 |
|---|---|---|
| 일일·주간 미션의 첫 조회가 겹치면 행이 두 개 생기거나 500 | 부하 측정 중 실제로 발생. 주간은 사용자 10명 모두에서 실패 | `INSERT ... ON CONFLICT DO NOTHING` 뒤 재조회 |
| 보상 수령이 겹치면 보상이 여러 번 적립 | 일일 20명 중 20명, 주간 20명 중 19명 | 조건부 UPDATE(`WHERE claimed = false`)에 성공한 요청만 적립 |
| 수령과 조회가 겹치면 "받음" 표시가 지워짐 | 일일 30명 중 21명 | 바뀐 컬럼만 UPDATE(`@DynamicUpdate`) |
| 요청 도중 자정이 지나면 이틀치 거리가 합쳐짐 | 2km가 5km로 응답 | 하루의 끝을 시작 시각에서 계산. `Clock`을 주입해 테스트에서 시각 지정 |
| 미션이 미터를 km로 취급 | 3,000m가 3,000km로 잡혀 5km 목표 달성 | 합계를 km로 바꾼 뒤 비교 |
| 공개 설정 저장이 겹치면 500 | 사용자 10명 모두에서 실패 | 설정 행을 `SELECT ... FOR UPDATE`로 잠금 |
| 쇼룸의 최고 페이스가 항상 0 | `master`의 친구 쇼룸 GIF에 "최고 페이스 0'00""으로 찍혀 있음 | 0보다 큰 페이스의 최솟값. 위 쇼룸 화면에는 값이 표시됨 |

잠금을 넣은 공개 설정 저장은 따로 부하를 걸었다(동시 10명). 사용자 4,000명에게 흩어 보내면 잠금이 있을 때와 없을 때의 중앙값이 10.0ms로 같았고, 잠금이 없는 빌드는 회당 3~7건이 실패했다.

### 남은 것

- 인증이 없다. 모든 API가 경로의 사용자 ID를 그대로 믿는다. 프로젝트 전체의 설계 범위라 손대지 않았다.
- 글로벌 쇼룸의 무작위 사용자 선택(전체 정렬)은 그대로다.
- 보상 수령 경로는 부하를 걸어 보지 않았다.
- 동시성 테스트는 사용자 10~30명을 반복해 경합을 유도한다. 수정 전 코드에서는 매번 실패했지만 반드시 잡는다는 보장은 아니다.

### 테스트 실행

프로젝트 당시에는 테스트 코드가 없었다. 이번에 12개 클래스 37개를 추가했다([Backend/src/test](Backend/src/test/java/com/runningcity)). Testcontainers로 PostgreSQL을 띄우므로 Docker가 실행 중이어야 한다. JDK 21이 필요하다.

```bash
cd Backend && sh ./gradlew test
```

스키마 변경 SQL은 [Backend/src/main/resources/perf](Backend/src/main/resources/perf)에 있다.
