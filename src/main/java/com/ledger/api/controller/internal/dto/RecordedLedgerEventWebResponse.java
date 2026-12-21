package com.ledger.api.controller.internal.dto;

import com.ledger.api.usecase.ledger.dto.RecordedLedgerEventAppResponse;
import io.swagger.v3.oas.annotations.media.Schema;

/** 기록한 이벤트의 거래 id. created 가 false 면 같은 이벤트가 이미 있었다. */
@Schema(description = "기록한 원장 이벤트")
public record RecordedLedgerEventWebResponse(String eventType, String eventId, long transactionId, boolean created) {

    public static RecordedLedgerEventWebResponse from(RecordedLedgerEventAppResponse r) {
        return new RecordedLedgerEventWebResponse(r.eventType(), r.eventId(), r.transactionId(), r.created());
    }
}
