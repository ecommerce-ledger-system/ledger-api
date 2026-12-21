# ledger-api

E-commerce Ledger System 의 **원장(Ledger) 서비스**입니다. 계정, 분개 규칙, 잔액, 회계 기간(월 마감)을 가집니다.
원래 [backend](../backend) 안에 있던 원장 도메인을 그대로 떼어 냈습니다. 인증/인가는 없습니다.

```
board ──► gateway :8080 ─┬─ /api/v1/ledger/** ──► ledger-api :8082   ← 이 저장소
                         └─ /api/v1/**        ──► backend    :8081 ──┐
                                                                      │ /internal/ledger/** (동기 REST)
                                                  ledger-api :8082 ◄──┘
```

- 바깥(board, Swagger)에서는 [gateway](../gateway)를 거쳐 `/api/v1/ledger/**`로 들어옵니다. 경로·요청·응답은 backend 에 있을 때와 같습니다.
- backend 는 회원 가입·주문 변경을 처리하면서 `/internal/ledger/**`를 직접 부릅니다. 이 경로는 gateway 에 없습니다.

## 기술 스택

| 구분 | 사용 기술 |
|---|---|
| 언어 | Java 21 (Gradle toolchain) |
| 프레임워크 | Spring Boot 3.5.16 (Web, Validation, Data JPA) |
| 데이터베이스 | H2 (개발: 파일 기반 `./data/ledger`, 테스트: 인메모리) |
| API 문서 | springdoc-openapi 2.8.17 |
| 테스트 | JUnit 5, Mockito, ArchUnit 1.5.1 |

구조 규칙(헥사고날 계층, 네이밍, 트랜잭션 경계)은 backend 와 같고 `ArchitectureTest`가 강제합니다. 설계 근거는 [backend/architecture.md](../backend/architecture.md)를 보세요.

## 시작하기

```bash
./gradlew bootRun            # http://localhost:8082
PORT=18082 ./gradlew bootRun # 포트 바꾸기
```

| 주소 | 내용 |
|---|---|
| http://localhost:8082/swagger-ui.html | Swagger UI (gateway 를 거치면 http://localhost:8080/swagger-ui.html 에서 `ledger-api` 선택) |
| http://localhost:8082/v3/api-docs | OpenAPI 스펙 (JSON) |
| http://localhost:8082/h2-console | H2 콘솔 (JDBC URL `jdbc:h2:file:./data/ledger;AUTO_SERVER=TRUE`, 사용자 `sa`) |

## 공개 API (`/api/v1/ledger/**`, gateway 경유)

| 메서드 | 경로 | 설명 | 성공 응답 |
|---|---|---|---|
| `GET` | `/api/v1/ledger/transactions` | 원장 거래 목록, 분개 포함 (`referenceId`, `eventType`, `page`, `size`, 최신 순) | `200` |
| `POST` | `/api/v1/ledger/transactions` | 예치금 충전(`DEPOSIT_CHARGED`), 결산 정리 분개(`ADJUSTING_ENTRY`) 기록 | `201`, 이미 있으면 `200` |
| `POST` | `/api/v1/ledger/transactions/{transactionId}/reverse` | 역분개 (`effectiveAt`, `memo` 선택, 본문 생략 가능) | `201`, 이미 역분개했으면 `200` |
| `GET` | `/api/v1/ledger/trial-balance` | 시산표: 모든 계정의 지금 잔액 (수정 전·후는 기간 시산표로) | `200` |
| `GET` | `/api/v1/ledger/accounts/members/{memberId}` | 회원 예치금 계정과 잔액 (계정이 없으면 `404`) | `200` |
| `GET` | `/api/v1/ledger/accounts/{accountId}` | 계정과 잔액 | `200` |
| `GET` | `/api/v1/ledger/accounts/{accountId}/entries` | 계정별 원장 (`page`, `size`, 최신 순) | `200` |
| `GET` | `/api/v1/ledger/periods` | 마감한 회계 기간 목록 (최신 순) | `200` |
| `GET` | `/api/v1/ledger/periods/{period}/trial-balance` | 기간 시산표 (`period` 예: `2026-11`). 당기순이익, 계정별 기초 잔액, 기간 차변·대변, 정리·마감 분개 몫, 수정 전·후·마감 후 기말 잔액 | `200` |
| `POST` | `/api/v1/ledger/periods/{period}/close` | 기간 마감 (마감 분개 기록 포함). 그 기간 시산표를 돌려줌 | `200` |
| `POST` | `/api/v1/ledger/periods/{period}/reopen` | 기간 마감 취소 (가장 최근에 마감한 기간만). 다시 열린 그 기간 시산표를 돌려줌 | `200` |

- 같은 (`eventType`, `eventId`)는 한 번만 기록됩니다. 다시 보내면 기록하지 않고 기존 거래를 `200`으로 돌려줍니다.
- 공개 API로 기록할 수 있는 이벤트는 예치금 충전, 결산 정리 분개뿐입니다. 주문 이벤트(결제완료·취소·구매확정·예치금 예약 등)와 PG 정산 입금·회수를 보내면 `400`입니다. 이것들은 backend 가 내부 API(`POST /internal/ledger/events`)로 기록합니다.
- PG 정산 입금(`CREDIT_CARD_SETTLEMENT_RECEIVED`, `BANK_TRANSFER_SETTLEMENT_RECEIVED`, `MOBILE_SETTLEMENT_RECEIVED`)은 주문이 결제완료되면 결제완료 분개 바로 뒤에 같은 요청(한 트랜잭션)으로 함께 기록됩니다. 결제 금액 전체가 정산 대상이고, 수수료는 카드 2.2%, 계좌이체 1.0%, 휴대폰 3.5%(원 미만 버림)입니다. 결제수단 채권(1111/1120/1130)이 결제 금액만큼 줄고, 보통예금(1100)이 결제 금액 - 수수료, 지급수수료(5100)가 수수료만큼 늡니다.
- 카드·휴대폰 결제를 결제 후 취소하면 결제취소 분개와 함께 정산 회수(`CREDIT_CARD_SETTLEMENT_CANCELLED`, `MOBILE_SETTLEMENT_CANCELLED`)를 기록합니다. PG가 입금액과 수수료를 돌려받아 채권은 0, 보통예금과 지급수수료는 결제 전으로 돌아갑니다. 계좌이체 취소는 구매자 예치금으로 돌려주므로 정산 입금은 그대로입니다.
- 예치금 충전은 `memberId`가 필요하고, 그 회원의 예치금 계정이 없으면(가입하지 않은 회원) `400`입니다. 결산 정리 분개는 `adjustmentType`(`ACCRUED_REVENUE`, `ACCRUED_EXPENSE`, `PREPAID_EXPENSE`, `UNEARNED_REVENUE`, `BAD_DEBT_ALLOWANCE`)이 필요합니다.
- 회원 예치금 계정은 backend 가 가입을 처리할 때 내부 API(`PUT /internal/ledger/member-accounts/{memberId}`)로 만듭니다(코드 `10000 + 회원 id`). 주문 이벤트로 처음 쓸 때도 없으면 만들어집니다.
- 회원 예치금은 0원 아래로 내려가지 않습니다. 같은 회원 예치금으로 동시에 주문해도 잔액 잠금으로 줄을 세웁니다.
- 회계 기간은 한국 시간 기준 한 달이고, 거래는 `effectiveAt`이 속한 달에 들어갑니다. 끝난 달만, 오래된 달부터 차례로 마감할 수 있습니다(거래가 없는 달은 건너뛸 수 있음). 끝나지 않은 달, 이미 마감한 달, 앞 달에 마감 안 된 거래가 있으면 `409`입니다.
- 마감할 때 마감 분개(`CLOSING_ENTRY`)를 기록합니다. 수익·비용 계정 잔액을 0으로 만들고 당기순이익을 이익잉여금(3100)으로 넘깁니다. 그 달 마지막 순간(끝 1µs 전)으로 기록되고, 손익이 없으면 기록하지 않습니다. API로는 보낼 수 없습니다.
- 역분개는 거래의 분개를 차변·대변만 바꿔 같은 금액으로 기록(`REVERSAL`)합니다. API로 기록한 거래(충전, 결산 정리 분개)만 되돌릴 수 있고(주문 거래·마감 분개·역분개는 `400`), 한 거래는 한 번만 역분개됩니다. `effectiveAt`(없으면 지금)이 마감된 달이거나 회원 예치금이 0 아래로 내려가면 `409`입니다. 원 거래가 마감된 달이어도 역분개는 열린 달에 기록할 수 있습니다.
- 결산 정리 분개에 `"autoReverse": true`를 주면 다음 달 1일 00:00(한국 시간)자 역분개도 함께 기록합니다(자동 역분개). 다음 달 실제 입금·지급을 평소 계정으로 기록해도 이중으로 잡히지 않게 할 때 씁니다(주로 `ACCRUED_REVENUE`, `ACCRUED_EXPENSE`). 다른 이벤트에 주면 `400`입니다.
- 마감 취소는 가장 최근에 마감한 달부터 차례로 합니다(아니면 `409`). 저장한 기간 잔액을 지우고 마감 분개를 역분개하므로, 그 달로 다시 기록하고 다시 마감할 수 있습니다.
- 마감한 기간으로는 기록할 수 없습니다. `effectiveAt`이 마감된 달이면 원장 기록 API와, 그 기록을 부르는 backend 주문 API 모두 `409`입니다.

backend 가 보내는 주문 이벤트의 분개는 아래와 같습니다 (`order:{주문 번호}`가 `referenceId`).

| 주문 이벤트 | 원장 이벤트 | 분개 |
|---|---|---|
| 주문 생성 (예치금 사용) | `DEPOSIT_RESERVED` | 구매자 예치금 → 예치금 결제 예약금(2110) |
| 결제완료 `PAID` | 결제수단별 `*_PAYMENT_COMPLETED` + `*_SETTLEMENT_RECEIVED` + `DEPOSIT_PAYMENT_COMPLETED` | 미수금(1111/1120/1130) → 주문결제보관금(2100), 바로 PG 정산 입금(미수금 → 보통예금 + 지급수수료), 2110 → 2100 |
| 결제 전 취소 `CREATED → CANCELLED` | `DEPOSIT_RESERVATION_RELEASED` | 2110 → 구매자 예치금 |
| 결제 후 취소 `PAID·PREPARING → CANCELLED` | 결제수단별 `*_PAYMENT_CANCELLED` (+ 카드·휴대폰 `*_SETTLEMENT_CANCELLED`) + `DEPOSIT_PAYMENT_CANCELLED` | 카드·휴대폰은 역분개하고 PG 가 입금액·수수료를 회수, 계좌이체와 예치금은 구매자 예치금으로 환불 |
| 구매확정 `CONFIRMED` | `PURCHASE_CONFIRMED` | 2100 → 판매자 예치금(금액 - 수수료) + 판매수수료 수익(4100) |

금액이 0원인 줄은 backend 가 보내지 않습니다. 원장이 거절하면(예치금 부족 등) backend 의 주문 변경도 함께 롤백됩니다.

## 내부 API (`/internal/ledger/**`, backend 전용)

backend 가 자기 DB 트랜잭션 안에서(커밋 전에) 부릅니다. 오류 응답 모양은 공개 API 와 같고, backend 는 상태·메시지를 그대로 자기 응답으로 옮깁니다.

| 메서드 | 경로 | 설명 | 성공 응답 |
|---|---|---|---|
| `POST` | `/internal/ledger/events` | 주문 이벤트 1~20건을 **한 트랜잭션으로** 기록. 하나라도 거절되면(예치금 부족 `409`, 마감된 기간 `409` 등) 아무것도 기록하지 않음 | `200` `[{eventType, eventId, transactionId, created}]` |
| `POST` | `/internal/ledger/transactions/{id}/compensate` | 보상 역분개. 공개 역분개와 달리 주문 거래도 되돌릴 수 있음 (`effectiveAt`, `memo` 선택) | `201`, 이미 되돌렸으면 `200` |
| `PUT` | `/internal/ledger/member-accounts/{memberId}` | 회원 예치금 계정 만들기 (이미 있으면 그대로) | `204` |
| `DELETE` | `/internal/ledger/data` | 원장 전체 초기화 (backend 의 데모 데이터 초기화용). `app.demo-data.enabled: false`면 `404` | `204` |

- **멱등**: 같은 (`eventType`, `eventId`)는 한 번만 기록됩니다. 다시 보내면 기존 거래 id 와 `created: false`를 돌려줍니다. backend 는 `order:{번호}`, `order_history:{이력 id}`를 `eventId`로 씁니다.
- `created`는 backend 의 보상에 쓰입니다. backend 트랜잭션이 롤백되면 그 요청이 **새로 만든** 거래만 `compensate`로 되돌립니다.
- `CLOSING_ENTRY`, `REVERSAL`은 이벤트로 보낼 수 없습니다(`400`).
- **`X-Clock-Override`** (ISO-8601 시각): `app.demo-data.enabled: true`일 때만, 그 요청 동안 "지금"을 이 시각으로 둡니다. backend 데모 데이터가 과거 사건을 그때 시각으로 기록할 때 보냅니다(`recordedAt`, 기본 `effectiveAt`).

## 프로젝트 구조

```
src/main/java/com/ledger/api
├── controller/
│   ├── ledger/                  공개 원장 API (/api/v1/ledger/**)
│   ├── internal/                backend 전용 API (/internal/ledger/**)
│   └── dto/                     페이지, 에러 스키마
├── usecase/ledger/              조회, 기록, 역분개·보상, 마감, 회원 계정, 초기화
├── ledger/                      Ledger 도메인 (계정, 분개 규칙, 잔액 전기, 회계 기간)
│   ├── domain/  application/  adapter/out/persistence/
├── common/                      예외, 페이지, 시각(OverridableClock), 웹 공통
└── config/                      Clock, OpenAPI, ClockOverrideFilter
```

## 테스트

```bash
./gradlew test
```

인메모리 H2 를 쓰므로 `./data`를 건드리지 않습니다. 테스트 회원은 내부 API 로 예치금 계정만 만들어 씁니다(`LedgerApiSupport.newMember`).

## 옛 ledger-api(`ledger-system/ledger-api`)와 다른 점

| 항목 | 옛 ledger-api | 이 저장소 |
|---|---|---|
| 언어/스택 | Kotlin, Boot 4, JPA(쓰기) + MyBatis(읽기) | Java 21, Boot 3.5, JPA |
| DB | PostgreSQL + Flyway V1~V7 | H2 + `ddl-auto: update`, 시스템 계정 16개는 기동할 때 없는 것만 채움 |
| 잔액 전기 | `UPDATE … FROM` 한 문장으로 검사·갱신 | 잔액 행을 account id 순서로 쓰기 잠금한 뒤 도메인(`LedgerBalance.post`)이 검사·갱신 |
| 회원 계정 코드 | 시퀀스로 10000부터 순번 | `10000 + 회원 id` |
| `POST /transactions` 이벤트 | 13종 모두 (마감 분개 `CLOSING_ENTRY`는 없었음) | `DEPOSIT_CHARGED`, `ADJUSTING_ENTRY`만 (나머지는 주문 유스케이스가 기록) |
| 충전 회원 확인 | 하지 않음 | 회원 예치금 계정이 없으면 `400` |
| 없앤 API | — | `GET /transactions/{id}`, `GET /accounts` (board 가 쓰지 않음). 회원 계정 생성은 `/internal/ledger/member-accounts/{id}` 로 옮김 |
| 동시 기록 충돌 | 먼저 기록된 거래를 돌려줌 | `409` (다시 보내면 기존 거래를 `200`으로 돌려줌) |
| 시각 타입 | `OffsetDateTime` | `Instant` (UTC) |
| 메트릭/트레이싱 | Micrometer, OpenTelemetry | 없음 |

## 운영 전에 채워야 할 것

- 인증/인가 (H2 콘솔과 Swagger UI도 열려 있습니다)
- DB 마이그레이션 도구 (지금은 `ddl-auto: update`에 의존합니다)
- 예치금 출금, 충전 취소 (지금은 예치금이 쌓이기만 합니다)
- 정렬 옵션과 커서 기반 페이징

자세한 내용은 [architecture.md의 13장](architecture.md#13-아직-하지-않은-것)을 참고하세요.
