package com.ledger.api.usecase.ledger;

import com.ledger.api.usecase.ledger.dto.PostLedgerTransactionAppResponse;
import com.ledger.api.usecase.ledger.dto.ReverseLedgerTransactionAppRequest;

/**
 * 보상 역분개 유스케이스. backend 가 원장 기록 뒤 자기 트랜잭션을 롤백했을 때, 남은 원장 거래를 되돌린다.
 *
 * <p>공개 역분개 API 와 달리 주문 거래도 되돌린다. 역분개와 마감 분개는 되돌리지 않는다. 한 거래는 한 번만 역분개된다.
 */
public interface CompensateLedgerTransactionUseCase {

    /** created 가 false 면 이미 역분개되어 있어 그 역분개를 돌려준 것이다. */
    PostLedgerTransactionAppResponse compensate(ReverseLedgerTransactionAppRequest request);
}
