package com.ledger.api.controller.ledger;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 원장 API 를 부르는 테스트 도우미. 테스트들이 같은 인메모리 DB 를 쓰므로 잔액은 차이로 확인한다.
 */
public record LedgerApiSupport(MockMvc mockMvc) {

    /** 회원 id. 회원은 backend 가 갖고 있으므로, 테스트마다 겹치지 않는 id 를 만들어 쓴다. */
    private static final AtomicLong MEMBER_IDS = new AtomicLong(1_000);

    /** backend 의 회원 가입이 하는 일: 새 회원 id 로 회원 예치금 계정을 만든다. */
    public long newMember() throws Exception {
        long memberId = MEMBER_IDS.incrementAndGet();
        mockMvc.perform(put("/internal/ledger/member-accounts/{id}", memberId))
                .andExpect(status().isNoContent());
        return memberId;
    }

    /** backend 의 주문 유스케이스가 하는 일: 업무 이벤트들을 한 번에 기록한다. */
    public ResultActions recordEvents(String eventsJson) throws Exception {
        return mockMvc.perform(post("/internal/ledger/events")
                .contentType(MediaType.APPLICATION_JSON).content("{\"events\": " + eventsJson + "}"));
    }

    public ResultActions postTransaction(String json) throws Exception {
        return mockMvc.perform(post("/api/v1/ledger/transactions")
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    public ResultActions charge(long memberId, long amount, String requestId) throws Exception {
        return postTransaction("""
                {"eventType": "DEPOSIT_CHARGED", "eventId": "deposit_charge:%s", "referenceId": "member:%d",
                 "effectiveAt": "2026-12-13T10:00:00+09:00", "amount": %d, "memberId": %d}
                """.formatted(requestId, memberId, amount, memberId));
    }

    public void charge(long memberId, long amount) throws Exception {
        charge(memberId, amount, UUID.randomUUID().toString()).andExpect(status().isCreated());
    }

    public long memberBalance(long memberId) throws Exception {
        String body = mockMvc.perform(get("/api/v1/ledger/accounts/members/{id}", memberId))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.balance")).longValue();
    }

    /** 시스템 계정 코드 → 잔액 (지금 잔액 시산표) */
    public Map<String, Long> systemBalances() throws Exception {
        return balances();
    }

    /** 계정 코드 → 지금 잔액 */
    public Map<String, Long> balances() throws Exception {
        String body = mockMvc.perform(get("/api/v1/ledger/trial-balance"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> rows = JsonPath.read(body, "$");
        return rows.stream().collect(java.util.stream.Collectors.toMap(
                r -> (String) r.get("accountCode"), r -> ((Number) r.get("balance")).longValue()));
    }

    public static long diff(Map<String, Long> before, Map<String, Long> after, String code) {
        return after.getOrDefault(code, 0L) - before.getOrDefault(code, 0L);
    }
}
