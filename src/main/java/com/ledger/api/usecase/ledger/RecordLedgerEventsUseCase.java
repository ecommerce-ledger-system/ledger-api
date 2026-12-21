package com.ledger.api.usecase.ledger;

import com.ledger.api.usecase.ledger.dto.RecordLedgerEventAppRequest;
import com.ledger.api.usecase.ledger.dto.RecordedLedgerEventAppResponse;

import java.util.List;

/**
 * 업무 이벤트(주문 생성·결제완료·취소·구매확정 등)를 원장에 기록하는 유스케이스. backend 가 내부 API 로 부른다.
 *
 * <p>요청한 이벤트를 모두 한 트랜잭션에서 기록한다. 하나라도 실패하면 아무것도 남지 않는다.
 * 같은 (eventType, eventId) 는 한 번만 기록되므로 다시 보내도 안전하다.
 */
public interface RecordLedgerEventsUseCase {

    List<RecordedLedgerEventAppResponse> record(List<RecordLedgerEventAppRequest> requests);
}
