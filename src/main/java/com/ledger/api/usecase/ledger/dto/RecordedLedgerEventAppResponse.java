package com.ledger.api.usecase.ledger.dto;

/**
 * 기록한 이벤트의 거래 id.
 *
 * @param created false 면 같은 이벤트가 이미 있어 기존 거래를 돌려준 것이다 (보상 대상이 아니다)
 */
public record RecordedLedgerEventAppResponse(String eventType, String eventId, long transactionId, boolean created) {
}
