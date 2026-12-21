package com.ledger.api.controller.internal;

import com.jayway.jsonpath.JsonPath;
import com.ledger.api.controller.ledger.LedgerApiSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * backend 전용 내부 API: 업무 이벤트 기록, 보상 역분개, 회원 예치금 계정 생성, 초기화, 과거 시각 헤더.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LedgerInternalControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private LedgerApiSupport api;
    private long buyer;
    private long seller;
    private String order;

    @BeforeEach
    void setUp() throws Exception {
        api = new LedgerApiSupport(mockMvc);
        buyer = api.newMember();
        seller = api.newMember();
        order = "order:" + UUID.randomUUID();
    }

    @Test
    @DisplayName("회원 예치금 계정 생성은 멱등이다 (두 번 불러도 계정 하나, 잔액 그대로)")
    void registerMemberAccountIsIdempotent() throws Exception {
        api.charge(buyer, 1_000);
        mockMvc.perform(put("/internal/ledger/member-accounts/{id}", buyer)).andExpect(status().isNoContent());
        assertThat(api.memberBalance(buyer)).isEqualTo(1_000);
    }

    @Test
    @DisplayName("결제완료 이벤트 묶음을 한 번에 기록하고, 같은 묶음을 다시 보내면 created=false 로 같은 거래를 돌려준다")
    void recordBatchIdempotently() throws Exception {
        api.charge(buyer, 5_000);
        String events = """
                [{"eventType": "DEPOSIT_RESERVED", "eventId": "%1$s", "referenceId": "%1$s",
                  "effectiveAt": "2026-12-13T11:00:00+09:00", "amount": 2000, "buyerId": %2$d},
                 {"eventType": "CREDIT_CARD_PAYMENT_COMPLETED", "eventId": "%1$s:h1", "referenceId": "%1$s",
                  "effectiveAt": "2026-12-13T11:01:00+09:00", "amount": 8000},
                 {"eventType": "CREDIT_CARD_SETTLEMENT_RECEIVED", "eventId": "%1$s:h1", "referenceId": "%1$s",
                  "effectiveAt": "2026-12-13T11:01:00+09:00", "amount": 8000, "fee": 176},
                 {"eventType": "DEPOSIT_PAYMENT_COMPLETED", "eventId": "%1$s:h1", "referenceId": "%1$s",
                  "effectiveAt": "2026-12-13T11:01:00+09:00", "amount": 2000}]
                """.formatted(order, buyer);

        String first = api.recordEvents(events)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].eventType").value("DEPOSIT_RESERVED"))
                .andExpect(jsonPath("$[0].created").value(true))
                .andExpect(jsonPath("$[3].created").value(true))
                .andReturn().getResponse().getContentAsString();
        String again = api.recordEvents(events)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].created").value(false))
                .andExpect(jsonPath("$[3].created").value(false))
                .andReturn().getResponse().getContentAsString();

        assertThat((Object) JsonPath.read(again, "$[*].transactionId"))
                .isEqualTo(JsonPath.read(first, "$[*].transactionId"));
        assertThat(api.memberBalance(buyer)).isEqualTo(3_000);
        assertThat(transactionCount(order)).isEqualTo(4);
    }

    @Test
    @DisplayName("묶음 중 하나라도 실패하면(예치금 부족) 409 이고 아무것도 기록되지 않는다")
    void batchIsAtomic() throws Exception {
        api.charge(buyer, 1_000);
        api.recordEvents("""
                [{"eventType": "CREDIT_CARD_PAYMENT_COMPLETED", "eventId": "%1$s:h1", "referenceId": "%1$s",
                  "effectiveAt": "2026-12-13T11:01:00+09:00", "amount": 8000},
                 {"eventType": "DEPOSIT_RESERVED", "eventId": "%1$s", "referenceId": "%1$s",
                  "effectiveAt": "2026-12-13T11:00:00+09:00", "amount": 5000, "buyerId": %2$d}]
                """.formatted(order, buyer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").exists());

        assertThat(transactionCount(order)).isZero();
        assertThat(api.memberBalance(buyer)).isEqualTo(1_000);
    }

    @Test
    @DisplayName("마감 분개·역분개는 기록할 수 없고(400), 검증 실패는 fieldErrors 로 돌아온다")
    void rejectsInvalidEvents() throws Exception {
        api.recordEvents("""
                [{"eventType": "REVERSAL", "eventId": "x", "referenceId": "x",
                  "effectiveAt": "2026-12-13T11:00:00+09:00", "amount": 1}]
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("REVERSAL")));
        api.recordEvents("[]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.events").exists());
        api.recordEvents("""
                [{"eventType": "DEPOSIT_RESERVED", "referenceId": "x", "amount": -1}]
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors['events[0].eventId']").exists())
                .andExpect(jsonPath("$.fieldErrors['events[0].amount']").exists());
    }

    @Test
    @DisplayName("보상 역분개는 주문 거래도 되돌리고(201), 다시 부르면 200 으로 같은 역분개를 돌려준다")
    void compensateOrderTransaction() throws Exception {
        api.charge(buyer, 3_000);
        String recorded = api.recordEvents("""
                [{"eventType": "DEPOSIT_RESERVED", "eventId": "%1$s", "referenceId": "%1$s",
                  "effectiveAt": "2026-12-13T11:00:00+09:00", "amount": 3000, "buyerId": %2$d}]
                """.formatted(order, buyer)).andReturn().getResponse().getContentAsString();
        long reserved = ((Number) JsonPath.read(recorded, "$[0].transactionId")).longValue();
        assertThat(api.memberBalance(buyer)).isZero();

        long reversal = id(compensate(reserved)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.eventType").value("REVERSAL"))
                .andExpect(jsonPath("$.reversalOf").value(reserved)));
        assertThat(id(compensate(reserved).andExpect(status().isOk()))).isEqualTo(reversal);
        assertThat(api.memberBalance(buyer)).isEqualTo(3_000);

        compensate(reversal).andExpect(status().isBadRequest());
        compensate(Long.MAX_VALUE).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("X-Clock-Override 헤더가 있으면 그 시각을 기록 시각(recordedAt)으로 쓴다 (데모 데이터)")
    void clockOverrideHeader() throws Exception {
        mockMvc.perform(post("/internal/ledger/events")
                        .header("X-Clock-Override", "2026-11-05T01:02:03Z")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"events": [{"eventType": "CREDIT_CARD_PAYMENT_COMPLETED", "eventId": "%1$s:h1",
                                  "referenceId": "%1$s", "effectiveAt": "2026-11-05T01:00:00Z", "amount": 1000}]}
                                """.formatted(order)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/ledger/transactions").param("referenceId", order))
                .andExpect(jsonPath("$.content[0].recordedAt").value("2026-11-05T01:02:03Z"));
    }

    @Test
    @DisplayName("초기화하면 거래와 회원 예치금 계정이 지워지고 시스템 계정 잔액이 0 이 된다")
    void reset() throws Exception {
        api.charge(buyer, 1_000);
        mockMvc.perform(delete("/internal/ledger/data")).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/ledger/transactions").param("size", "1"))
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/v1/ledger/accounts/members/{id}", buyer)).andExpect(status().isNotFound());
        assertThat(api.balances().values()).containsOnly(0L);
    }

    private ResultActions compensate(long transactionId) throws Exception {
        return mockMvc.perform(post("/internal/ledger/transactions/{id}/compensate", transactionId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"memo\": \"보상\"}"));
    }

    private long transactionCount(String referenceId) throws Exception {
        String body = mockMvc.perform(get("/api/v1/ledger/transactions").param("referenceId", referenceId))
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.totalElements")).longValue();
    }

    private static long id(ResultActions result) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.transactionId")).longValue();
    }
}
