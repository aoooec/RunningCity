# RCV2-20 provider adapter fake-only spike evidence

- 상태: `Comparison Complete / Official SDK Candidate Pass / Spring AI No-Go / Adoption Pending`
- 기준일: 2026-09-04
- 실행 환경: Spring Boot 3.5.16, Java 21, Gradle 8.13, local loopback fake server
- live API key/call: 없음
- current worker/job/DB/persistence 변경: 없음

## 비교 경계

두 후보는 accepted provider-neutral failure contract `16bf39f465a49d52fe11817b12ba7bde7c24f280` 뒤 같은 common projection/gateway/fake 기반을 사용했다.

- common final: `a772ca42507000e25b1043d36793248732cf0bce`
- common tree: `bbdac592746db475935ae495907e0c81623ca7f2`
- common 변경: 17 paths, `+1115/-6`
- provider projection: frozen input branch에 따라 `PROPOSAL` 또는 `REPORT_ONLY` root-object strict schema 선택
- final validation: 모든 provider output이 기존 `StrictCoachingOutputParser`와 `CoachingOutputDomainValidator`를 통과
- fixture: HTTP 13, response 7, transport 2 scenarios; observed outbound request는 scenario마다 1

API family가 다르므로 결과를 framework만의 성능 차이라고 주장하지 않는다. Spring AI 후보는 Chat Completions, official SDK 후보는 Responses API를 사용했다.

## exact candidate

| 후보 | dependency | final / tree | 후보 diff |
| --- | --- | --- | --- |
| Spring AI | `org.springframework.ai:spring-ai-openai:1.1.8` | `b7132f08b37dd9ad3a3b88597de4adf9e742cfd5` / `e75aef6cb95199a8677ed7a69a55f0468dfe0bbc` | 3 paths, `+549`; adapter 223, test 325 lines |
| OpenAI official Java SDK | `com.openai:openai-java:4.57.0` | `a91ec91ec8aef19cf85658ffb3b7a78f186a9b13` / `9cca7c6af46fe8d03d523ecd11a066a039a9d886` | 3 paths, `+541`; adapter 221, test 319 lines |

직접 dependency artifact SHA-256:

- `spring-ai-openai-1.1.8.jar`: `17705f1bddead09d7e546ab32249e18c7a3f89c2895aa5e48da0365e067680b9`
- `openai-java-4.57.0.jar`: `3aa05a8b346984177580e17f0188d895f9a21e0664999fc124beeccc2e284a5f`
- official SDK runtime core `openai-java-core-4.57.0.jar`: `5e0018709a8d831836b1b2b9260a38c74908a4b457f82f79f8ebf532947efb21`
- official SDK HTTP client `openai-java-client-okhttp-4.57.0.jar`: `ec624df5c6019e2193d5d56ee7a16c191bb137352b4e884cdcfbdc97beb3651c`

## 동일 계약 결과

| 판정 | Spring AI 1.1.8 | Official SDK 4.57.0 |
| --- | --- | --- |
| strict branch projection request | PASS | PASS |
| shared strict parser/domain validator 강제 | PASS | PASS |
| HTTP 13종 stable failure mapping | PASS | PASS |
| timeout/connection mapping | PASS | PASS |
| internal retry/schema repair | 0; scenario별 request 1 | 0; scenario별 request 1 |
| success model/token/latency metadata | PASS | PASS |
| provider request ID | unavailable | `x-request-id` 보존 PASS |
| structured refusal | **FAIL** — framework mapping에서 refusal을 잃고 `CONTENT_MISSING`으로 관찰 | PASS — `REFUSAL` 보존 |
| current Spring Web DEBUG log에서 prompt 0 | **FAIL** — `DefaultRestClient`가 request object와 raw prompt를 기록 | PASS — SDK client logging `OFF`, captured canary 0 |
| exception의 prompt/raw body/API key | PASS | PASS |
| application context/full regression | PASS | PASS |

Spring AI의 두 실패는 accepted STOP 조건이다. 특히 현재 application configuration은 `org.springframework.web: DEBUG`라 prompt 노출이 가상의 설정 조합이 아니다. Spring 후보를 채택하려면 global logging 정책과 framework response mapping을 별도로 우회해야 하며, 후보 adapter/test 크기도 official SDK보다 작지 않아 framework 도입 이점으로 상쇄되지 않는다.

## dependency·build 영향

| 항목 | Common | Spring AI | Official SDK |
| --- | ---: | ---: | ---: |
| bootJar bytes | 71,717,292 | 78,379,189 | 134,391,402 |
| common 대비 증가 | - | 6,661,897 | 62,674,110 |
| Backend tests | 200 total / 66 skip / 134 executed PASS | 207 / 66 / 141 PASS | 207 / 66 / 141 PASS |
| Python contract tests | 76 PASS | 76 PASS | 76 PASS |

Spring AI는 `spring-ai-model/retry`, Spring WebFlux와 관련 transitive dependency를 추가한다. Official SDK의 약 55.9 MB `openai-java-core`가 jar 증가의 대부분이다. official candidate는 Boot dependency management 아래 `jackson-module-kotlin 2.21.4`가 요구하는 `kotlin-reflect 2.1.21` 대신 `1.9.25`로 해석됐다. 실제 fake response parsing, full test와 application context는 PASS했지만 이 resolution은 production integration 때 다시 확인할 residual dependency risk다. 기준 common도 Jackson 2.21.4를 사용하므로 official SDK가 Jackson 자체를 올린 것은 아니다.

## 판정과 추천

- Spring AI: `NO-GO`. refusal taxonomy와 current debug-log privacy gate를 위반했다.
- Official SDK: `FAKE-ONLY CONTRACT PASS / GO FOR ADOPTION DECISION`. 동일 계약을 모두 지켰고 adapter/test 코드도 더 작지만, 큰 binary 증가와 Kotlin resolution risk는 남는다.
- HUB 추천: common final을 수락하고 official SDK 4.57.0을 production integration 방향으로 선택한다. 다만 이 문서만으로 candidate commit을 production branch에 merge하거나 worker/job/DB를 연결하지 않는다.

다음 사용자-HUB 결정은 official candidate 선택 여부다. 선택하면 `RCV2-32B/C` 책임과 겹치지 않게 dependency·adapter 도입, durable job failure mapping과 report/proposal persistence를 별도 구현 계획으로 나눈다. live OpenAI smoke는 그 뒤에도 별도 승인과 secret-safe 실행이 필요하다.

## 검증·claim 한계

실행한 검증은 loopback fake-only HTTP, strict request shape, stable failure, observed call count, default/current debug log canary, full local regression과 build artifact 비교다. production network, 실제 OpenAI schema 수락·refusal·latency·quality·rate limit, 운영 비용/SLO, durable retry/persistence, cancellation propagation과 end-user coaching loop는 검증하지 않았다.

따라서 지금 사용할 수 있는 표현은 “동일한 provider-neutral 계약과 fault fixture로 두 Java integration 후보를 비교해 hidden retry를 차단하고, refusal·로그 노출·metadata·dependency 비용을 근거로 official SDK를 추천했다”까지다. production reliability나 AI 품질·성능 개선으로 표현하지 않는다.
