package com.ledger.api.controller.internal.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 한 트랜잭션으로 기록할 이벤트들. */
@Schema(description = "원장 이벤트 기록 요청")
public record RecordLedgerEventsWebRequest(
        @NotEmpty(message = "events는 1건 이상이어야 합니다.")
        @Size(max = 20, message = "events는 20건 이하여야 합니다.")
        List<@Valid LedgerEventWebRequest> events
) {
}
