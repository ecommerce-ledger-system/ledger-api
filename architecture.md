# Architecture — ledger-api

원장 서비스의 구조를 설명한다. backend 에서 원장 도메인을 떼어 낸 것이라, **계층·네이밍·트랜잭션 경계·예외 처리·페이지네이션 규칙은 [backend/architecture.md](../backend/architecture.md) 4~8장과 같다** (`ArchitectureTest`도 같은 규칙). 이 문서는 원장에만 있는 것을 적는다.

- **기술 스택** — Spring Boot 3.5.16 / Java 21 (toolchain) / Gradle 9.2.1 (래퍼 포함)
- **저장소** — H2. 개발용은 파일 기반(`./data/ledger`), 테스트는 인메모리
- **포트** — `8082`. 바깥 요청은 gateway(:8080)의 `/api/v1/ledger/**` 라우트로, backend 요청은 `/internal/ledger/**`로 직접 들어온다
- **API 문서** — `http://localhost:8082/swagger-ui.html` (gateway 에서는 `http://localhost:8080/swagger-ui.html`의 `ledger-api`)

---

## 1. 서비스 경계

```
board ──► gateway ──► /api/v1/ledger/**     공개: 조회, 예치금 충전, 결산 정리 분개, 역분개, 월 마감·취소
backend ───────────► /internal/ledger/**    내부: 주문 이벤트 일괄 기록, 보상 역분개, 회원 계정, 초기화
```

- **분개 규칙은 원장이 가진다.** backend 는 이벤트 종류와 금액·회원·수수료만 보낸다(`RecordLedgerEventsUseCase` → `LedgerService.post`).
- **일괄 기록은 한 트랜잭션이다.** 결제완료처럼 한 주문 이력이 이벤트 여럿(결제완료 + PG 정산 입금 + 예치금 사용)을 만들면 한 요청으로 받아 함께 기록하거나 함께 거절한다.
- **멱등** — (eventType, eventId) 유일 제약. 다시 받으면 기존 거래와 `created: false`를 돌려준다. backend 는 같은 요청을 다시 보내도 안전하고, 롤백했을 때 `created: true`인 거래만 보상한다.
- **보상 역분개** — `CompensateLedgerTransactionUseCase`는 공개 역분개와 같은 `LedgerService.reverse`를 쓰되, 주문 거래도 되돌릴 수 있다(공개 API 는 `isManual` 이벤트만). 한 거래는 한 번만 역분개되므로 보상 재시도도 멱등이다.
- **회원** — 회원 테이블이 없다. 예치금 충전의 회원 확인은 "회원 예치금 계정이 있는가"(`LedgerService.hasMemberAccount`)로 하고, 계정은 backend 가 가입 때 `PUT /internal/ledger/member-accounts/{id}`로 만든다.
- **시각** — 데모 데이터가 과거 사건을 기록할 때 backend 가 `X-Clock-Override`를 보낸다. `ClockOverrideFilter`(`app.demo-data.enabled: true`일 때만 등록)가 그 요청을 `OverridableClock.at(시각)` 안에서 처리한다.

## 2. 패키지 구조

```
com.ledger.api
├── LedgerApiApplication.java
├── controller/
│   ├── dto/                               PageWebResponse, ErrorWebResponse
│   ├── ledger/                            LedgerController (공개 API) 와 웹 DTO
│   └── internal/                          LedgerInternalController (/internal/ledger) 와 웹 DTO
├── usecase/ledger/                        Post·Read·Reverse·Close·Reopen (공개), RecordLedgerEvents·Compensate·
│                                          RegisterMemberAccount·ResetLedger (내부), dto/, impl/
├── ledger/                                ← Ledger 도메인 (헥사고날)
│   ├── domain/
│   │   ├── LedgerEventType.java           이벤트 20종(PG 정산 입금·회수, 마감 분개, 역분개 포함)과 분개 규칙 (차변 합 = 대변 합), API 로 받는 이벤트 표시
│   │   ├── SystemAccount.java / AdjustmentType.java  시스템 계정과목 16개, 결산 정리 분개 종류
│   │   ├── LedgerTransaction.java / LedgerEntry.java  거래와 분개 (INSERT 전용), 계정별 전기 금액, 역분개 생성
│   │   ├── LedgerAccount.java / LedgerBalance.java    계정, 잔액 (회원 예치금은 0 아래로 못 내려감)
│   │   ├── AccountingPeriod.java          회계 기간 (한국 시간 기준 한 달), 마감 가능 시점
│   │   ├── ClosingLine.java               마감 분개로 0 으로 만들 손익 계정과 잔액
│   │   ├── PeriodBalance.java / AccountMovement.java / PeriodTrialBalance.java  기간 잔액, 기간 분개 합계, 기간 시산표
│   │   └── *Exception.java                400 / 404 / 409 / 500 으로 번역되는 업무 예외
│   ├── application/
│   │   ├── LedgerService.java             기록·전기·조회 (MANDATORY), 회원 계정 확보, 마감된 기간 기록 거부
│   │   ├── LedgerPeriodService.java       월 마감, 기간 시산표 (MANDATORY)
│   │   └── port/out/                      LedgerAccountRepositoryPort, LedgerTransactionRepositoryPort,
│   │                                      AccountingPeriodRepositoryPort
│   └── adapter/out/persistence/           6개 테이블 JPA 구현, 잔액 쓰기 잠금, SystemAccountInitializer
│
├── common/                                예외, 페이지, OverridableClock, GlobalExceptionHandler
└── config/                                Clock 빈, OpenAPI, ClockOverrideFilter
```

## 3. 원장 도메인

- `domain/LedgerEventType` — 업무 이벤트마다 분개 규칙을 갖는다. 계정과 차변·대변은 원장이 정하고, 부르는 쪽은 금액·회원 같은 값(`PostingInput`)만 넘긴다. `LedgerTransaction.postingsOf`가 입력을 검사하고 차변 합 = 대변 합을 확인한다.
- `domain/LedgerBalance.post` — 정상 잔액 방향 기준으로 잔액을 더한다. 회원 계정(회원 예치금)이 0 아래로 내려가면 `InsufficientDepositException`(409)을 던지고 바꾸지 않는다.
- `application/LedgerService` — 같은 (eventType, eventId)가 있으면 기존 거래를 돌려준다(멱등). 없으면 거래·분개를 INSERT하고, 계정별로 합친 금액을 **account id 오름차순으로 잔액을 쓰기 잠금하며** 전기한다. 같은 순서로 잠그므로 동시 전기끼리 교착하지 않는다.
- `adapter/out/persistence` — `ledger_balances`를 `PESSIMISTIC_WRITE`로 읽는다. 유일 제약 위반(같은 이벤트·같은 회원 계정의 동시 기록)과 잠금 대기 실패는 `LedgerConcurrentModificationException`(409)으로 바꾼다. `SystemAccountInitializer`가 기동할 때 시스템 계정과 잔액 행을 없는 것만 채운다.
- `application/LedgerPeriodService` — 월 마감과 기간 시산표. 아래 "회계 기간"을 본다.

#### 회계 기간 (월 마감)

- **기간** — 한국 시간(Asia/Seoul) 기준 한 달, [1일 00:00, 다음 달 1일 00:00). 거래는 `effective_at`이 속한 달에 들어간다. `accounting_periods`에는 **마감한 기간만** 남는다. 가장 늦게 끝나는 마감 기간의 끝이 마감선(closedThrough)이다.
- **마감** — 끝난 기간만, 오래된 것부터 차례로 마감한다. 마감선과 이 기간 사이에 거래가 있으면 그 달부터 마감해야 한다. 거래가 없는 달은 건너뛸 수 있다. 마감하면 직전 마감 기간의 기말 잔액을 기초 잔액으로, 이 기간 분개를 `ledger_entries`에서 집계해 계정별 `period_balances`를 저장한다. 기초 잔액도 분개도 없는 계정은 행을 만들지 않는다(행이 없으면 0). `ledger_balances`를 복사하지 않으므로, 결산 정리 분개를 다음 달에 그 달 날짜로 넣어도 맞는 기간에 들어간다.
- **마감된 기간 기록 거부** — `LedgerService.post`는 `effective_at`이 마감선 이전이면 `LedgerPeriodClosedException`(409)을 던진다. 같은 (eventType, eventId) 재요청은 그보다 먼저 기존 거래를 돌려준다.
- **마감과 기록이 겹칠 때** — 모든 분개 규칙은 시스템 계정을 하나 이상 쓴다(`LedgerEventTypeTest`가 확인). 마감은 먼저 **시스템 계정 잔액 16행을 account id 오름차순으로 쓰기 잠금**하고, 기록은 잔액을 잠근 **뒤에** 마감선을 확인한다. 그래서 기록이 먼저 잠갔으면 마감이 그 커밋을 기다렸다가 집계에 넣고, 마감이 먼저 잠갔으면 기록이 마감 커밋 뒤 마감선을 보고 거부된다. 잠그는 순서가 전기와 같아 교착하지 않는다. 대신 마감하는 동안 모든 기록이 잠깐 멈춘다.
- **마감 분개** — 마감은 잔액을 잠근 뒤, 기간 잔액을 저장하기 전에 `CLOSING_ENTRY`를 `LedgerService.post`로 기록한다. 마감 직전 수익·비용 계정 잔액을 반대쪽에 같은 금액으로 기록해 0으로 만들고(음수 잔액이면 같은 쪽), 차액(당기순이익)을 이익잉여금(3100)에 넘긴다(순이익이면 대변, 순손실이면 차변). effectiveAt은 기간 끝 1µs 전이라 그 기간에 들어가고, eventId는 `period:2026-11:1`처럼 차수를 붙인다(마감 취소 뒤 다시 마감하면 `:2`). 손익 잔액이 모두 0이면 기록하지 않는다. 진짜 거래라 `ledger_balances`도 함께 바뀌므로, 지금 잔액 시산표(`/trial-balance`)에서도 마감한 기간의 손익은 3100에 들어가 있다.
- **마감 취소** — 가장 최근에 마감한 기간만, 시스템 계정 잔액을 모두 잠근 뒤 취소한다(뒤 기간의 기초 잔액이 앞 기간의 기말 잔액이라 앞 기간은 먼저 취소할 수 없다). `period_balances`와 `accounting_periods` 행을 지워 마감선을 직전 마감 기간으로 되돌린 다음, 그 기간의 마감 분개를 같은 시각으로 역분개해 손익 계정 잔액을 되살린다. 원장은 지우지 않으므로 마감·취소 이력은 `referenceId=period:2026-11` 거래로 남는다.
- **역분개** — `REVERSAL` 거래는 원 거래의 분개를 차변·대변만 바꿔 같은 금액으로 기록한다. eventId는 원 거래 id라 (REVERSAL, 원 거래 id) 유일 제약으로 한 거래는 한 번만 역분개되고, referenceId는 원 거래와 같다. `ledger_transactions.reversal_of`에 원 거래 id를 남긴다. 기간 집계(기간 시산표의 수정 전 잔액 포함)에서는 원 거래 종류로 센다(결산 정리 분개의 역분개는 정리 분개 몫, 마감 분개의 역분개는 마감 분개 몫). API는 `isManual` 이벤트(충전, 결산 정리 분개)의 거래만 받는다. 주문 거래는 주문 상태와 함께 움직여야 해서 주문 상태 변경으로, 마감 분개는 마감 취소로 되돌린다.
- **PG 정산 입금** — 결제완료 직후 PG 가 대금을 바로 입금한다고 본다. `OrderLedgerPostings`가 결제완료 분개 바로 뒤에 `*_SETTLEMENT_RECEIVED`(보통예금 amount - fee, 지급수수료 fee / 채권 amount)를 같은 주문 이력 event_id 로 함께 기록하므로, 결제수단 채권(1111/1120/1130)은 결제가 끝나면 0 이다. 수수료율은 카드 2.2%, 계좌이체 1.0%, 휴대폰 3.5%(천분율 정수, 원 미만 버림)다. 카드·휴대폰 결제 후 취소는 결제취소(채권 대변)와 함께 `*_SETTLEMENT_CANCELLED`(채권 amount / 보통예금 amount - fee, 지급수수료 fee)로 PG 가 입금액과 수수료를 돌려받는다. 계좌이체 취소는 구매자 예치금으로 돌려주므로 정산 입금을 되돌리지 않는다. 정산 입금·회수는 주문 이벤트처럼 API 로 기록하거나 역분개할 수 없다.
- **자동 역분개** — 결산 정리 분개 요청에 `autoReverse`를 주면 `PostLedgerTransactionUseCaseImpl`이 같은 트랜잭션에서 다음 달 1일 00:00(한국 시간)자 역분개를 기록한다. 새로 기록했을 때만 역분개하므로 재요청이 역분개를 더 만들지 않는다. 역분개는 미래 날짜지만 지금 기록하므로 `ledger_balances`(지금 잔액)에서는 바로 상쇄되고, 기간 시산표에서는 다음 달 거래로 들어간다. 어느 정리 분개에 쓸지는 부르는 쪽이 정한다(대손충당금처럼 남아야 하는 것에는 쓰지 않는다).
- **손익 계정** — 마감 분개로 기말 잔액이 0이 되므로 다음 기간 기초 잔액도 0이다. 다른 계정은 직전 기말 잔액이 기초 잔액이다. 기간 시산표의 `preClosingBalance`(마감 분개 전, 수정 후)가 그 기간 손익이고, `netIncome`은 수익 합 - 비용 합이다. 마감 전인 기간은 마감 분개가 없으니 `preClosingBalance` = `closingBalance`다.
- **기간 시산표** — 마감된 기간은 저장된 값을, 마감 전 기간은 "직전 마감 잔액 + 그 뒤 분개"로 계산한다. 수정 전 기말 잔액은 **그 기간의** 결산 정리 분개만 뺀다.

## 4. 영속성

```sql
create table ledger_accounts (                      -- 계정과목. 시스템 계정 16개 + 회원 계정(회원당 하나)
    account_id bigint generated by default as identity,
    account_code varchar(100) not null,             -- 시스템 1100…5200, 회원 10000 + 회원 id
    account_name varchar(100) not null,
    account_type varchar(20) not null,              -- ASSET / LIABILITY / EQUITY / REVENUE / EXPENSE
    normal_balance varchar(6) not null,             -- DEBIT / CREDIT
    currency varchar(3) not null,
    owner_type varchar(20), owner_id bigint,        -- 회원 계정이면 MEMBER, 회원 id
    created_at timestamp(6) with time zone not null,
    primary key (account_id),
    constraint uk_ledger_accounts_code unique (account_code),
    constraint uk_ledger_accounts_owner unique (owner_type, owner_id)
)

create table ledger_transactions (                  -- 원장 거래 (INSERT 전용)
    transaction_id bigint generated by default as identity,
    event_type varchar(50) not null, event_id varchar(100) not null,
    reference_id varchar(100) not null,             -- order:1, member:3, adjustment:ACCRUED_EXPENSE
    effective_at timestamp(6) with time zone not null,
    recorded_at timestamp(6) with time zone not null,
    memo varchar(200),
    reversal_of bigint,                             -- 역분개(REVERSAL)면 원 거래 id
    primary key (transaction_id),
    constraint uk_ledger_transactions_event unique (event_type, event_id)   -- 멱등
)
create index idx_ledger_transactions_effective on ledger_transactions (effective_at)   -- 기간 집계·마감선 확인

create table ledger_entries (                       -- 분개 (INSERT 전용)
    entry_id bigint generated by default as identity,
    transaction_id bigint not null, account_id bigint not null,
    direction varchar(6) not null, amount bigint not null,
    created_at timestamp(6) with time zone not null,
    primary key (entry_id)
)

create table ledger_balances (                      -- 계정별 잔액 (전기 때 쓰기 잠금 후 갱신)
    account_id bigint not null,
    debit_total bigint not null, credit_total bigint not null,
    balance bigint not null,                        -- 정상 잔액 방향 기준
    version bigint not null,                        -- 잔액이 바뀐 횟수
    updated_at timestamp(6) with time zone not null,
    primary key (account_id)
)

create table accounting_periods (                   -- 마감한 회계 기간 (한국 시간 기준 한 달). 마감 취소 때 지운다
    period_id bigint generated by default as identity,
    period_code varchar(7) not null,                -- 2026-11
    start_at timestamp(6) with time zone not null,  -- 포함
    end_at timestamp(6) with time zone not null,    -- 미포함. max(end_at) 이 마감선
    closed_at timestamp(6) with time zone not null,
    primary key (period_id),
    constraint uk_accounting_periods_code unique (period_code),
    constraint uk_accounting_periods_start unique (start_at)
)

create table period_balances (                      -- 기간별 계정 잔액 (마감 때 INSERT, 빈 계정은 행 없음)
    period_id bigint not null, account_id bigint not null,
    opening_balance bigint not null,                -- 직전 기간 기말 잔액
    period_debit bigint not null, period_credit bigint not null,        -- 결산 정리 분개 포함
    adjusting_debit bigint not null, adjusting_credit bigint not null,  -- 그중 결산 정리 분개 몫
    closing_debit bigint default 0 not null, closing_credit bigint default 0 not null,  -- 그중 마감 분개 몫
    closing_balance bigint not null,                -- 기말 잔액 (마감 분개 후)
    primary key (period_id, account_id)
)
```

ledger-api의 Flyway 마이그레이션(V1~V7)은 옮기지 않았다. 스키마는 `ddl-auto`가, 시스템 계정 기준 데이터는 `SystemAccountInitializer`가 만든다. 회원 계정은 backend 가 가입 때 만들고, 없으면 처음 쓸 때(예치금 주문, 판매 대금 적립) 만들어진다.

`DELETE /internal/ledger/data`(데모 초기화)는 `LedgerPeriodService.deleteAll`이 마감처럼 시스템 계정 잔액을 먼저 잠근 뒤 마감 기간, 거래·분개, 회원 예치금 계정과 잔액을 지우고 시스템 계정 잔액을 0으로 만든다. 시스템 계정은 남는다.

## 5. 테스트

| 테스트 | 건수 | 띄우는 것 | 보는 것 |
|---|---|---|---|
| `ArchitectureTest` | 14 | 없음 (클래스 파일 분석) | backend 와 같은 구조 규칙 |
| `ledger/domain/LedgerEventTypeTest` | 53 | 없음 (순수 자바) | 분개 균형, 이벤트별 입력·계정, 전기 순서, 모든 이벤트가 시스템 계정을 씀, PG 정산 입금·회수, 마감 분개, 역분개 생성 |
| `ledger/domain/LedgerBalanceTest` | 4 | 없음 (순수 자바) | 정상 잔액 방향, 회원 예치금 음수 금지 |
| `ledger/domain/AccountingPeriodTest` | 9 | 없음 (순수 자바) | 한국 시간 기준 기간 경계, 마감 가능 시점, 기간 형식 |
| `ledger/domain/PeriodBalanceTest` | 8 | 없음 (순수 자바) | 기초 + 기간 분개 = 기말, 수정 전·마감 전 잔액, 역분개를 원 거래 종류로 셈 |
| `ledger/adapter/out/persistence/LedgerSchemaTest` | 1 | 스프링 + H2 | `event_type` 이 varchar 인지 |
| `controller/ledger/LedgerControllerTest` | 6 | 스프링 + H2 | 충전, 멱등, 거절되는 이벤트, 시산표, 계정별 원장 |
| `controller/ledger/LedgerPeriodTest` | 4 | 스프링 + H2 | 월 마감 흐름, 마감 취소와 다시 마감, 기록과 마감의 동시 실행 |
| `controller/ledger/LedgerReversalTest` | 5 | 스프링 + H2 | 역분개, 자동 역분개, 되돌릴 수 없는 거래 400, 없는 거래 404 |
| `controller/internal/LedgerInternalControllerTest` | 7 | 스프링 + H2 | 회원 계정 멱등, 일괄 기록 멱등·원자성(예치금 부족이면 하나도 안 남음), 거절(REVERSAL·빈 목록·검증), 보상 201/200/400/404, `X-Clock-Override`, 초기화 |
| `usecase/ledger/LedgerConcurrencyTest` | 1 | 스프링 + H2 | 같은 예치금으로 동시 기록해도 잔액보다 많이 빠지지 않음 |
| `common/…`, `LedgerApiApplicationTests` | 9 | | 시각, 에러 응답 형식, 컨텍스트 로딩 |

**총 121건.** 테스트 회원은 `LedgerApiSupport.newMember()`가 내부 API 로 예치금 계정만 만든다.

## 6. 설계 결정과 트레이드오프

**backend 와 동기 REST + 보상으로 묶었다.** (아웃박스·이벤트가 아니라)
→ 얻은 것: 주문 API 가 원장 결과(예치금 부족 409, 마감된 기간 409)를 그 자리에서 돌려준다. board 가 보는 동작이 한 프로세스였을 때와 같다.
→ 내준 것: ledger-api 가 멈추면 가입·주문이 `503`으로 실패한다. backend 가 원장 기록 뒤 롤백하면 보상 역분개가 원장에 남는다(지우지 않는 원장이라 이력으로는 맞다).

**잔액은 행 잠금으로 줄을 세운다.** (ledger-api는 조건부 `UPDATE … FROM` 한 문장이었다)
→ 얻은 것: H2와 JPA만으로 같은 보장을 하고, 예치금 부족 판단이 도메인(`LedgerBalance.post`)에 있다.
→ 내준 것: 같은 계정(특히 주문결제보관금 2100)을 쓰는 기록이 직렬화된다. H2 잠금 대기가 길어지면 409가 난다.

**기간 잔액은 분개를 `effective_at`으로 집계해 만든다.** (`ledger_balances` 스냅샷을 복사하지 않는다)
→ 얻은 것: 다음 달에 지난달 날짜로 넣은 결산 정리 분개가 맞는 기간에 들어가고, 계정 사이에 시점이 섞이지 않는다.
→ 내준 것: 마감 때 그 기간 분개 전체를 한 번 훑는다. 마감 중에는 시스템 계정 잔액을 잠가 모든 기록이 잠깐 멈춘다.

## 7. 아직 하지 않은 것

- 인증/인가, 내부 API 보호 — `/internal/ledger/**`는 gateway 에 라우트가 없을 뿐 막혀 있지 않다
- DB 마이그레이션 도구 (`ddl-auto: update`에 의존 중)
- 비용 지급·미수수익 입금 이벤트, PG 정산 대사
- 예치금 출금(회원 예치금 → 은행 계좌)과 충전 취소 — 지금은 예치금이 쌓이기만 한다
- 원장 조회 중 board 가 쓰지 않는 것 — 거래 단건(`GET /ledger/transactions/{id}`), 전체 계정 목록(`GET /ledger/accounts`)
- 원장 메트릭 — 옛 ledger-api의 기록 수·금액·중복 수 카운터
