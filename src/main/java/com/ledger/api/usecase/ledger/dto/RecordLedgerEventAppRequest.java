package com.ledger.api.usecase.ledger.dto;

import java.time.Instant;

/**
 * 원장에 기록할 업무 이벤트 하나. 분개 규칙(어느 계정에 얼마)은 원장이 eventType 으로 정한다.
 *
 * @param eventId     같은 (eventType, eventId) 는 한 번만 기록된다 (예: order:1, order_history:3)
 * @param referenceId 업무 대상 (예: order:1)
 * @param effectiveAt 업무상 발생 시각
 * @param fee         판매수수료(PURCHASE_CONFIRMED) 또는 PG 수수료(*_SETTLEMENT_*)
 * @param sellerId    판매자 회원 id (PURCHASE_CONFIRMED)
 * @param buyerId     구매자 회원 id (예치금 관련, 계좌이체 결제 취소)
 */
public record RecordLedgerEventAppRequest(
        String eventType,
        String eventId,
        String referenceId,
        Instant effectiveAt,
        long amount,
        Long fee,
        Long sellerId,
        Long buyerId,
        String memo
) {
}
