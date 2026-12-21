package com.ledger.api.controller.internal.dto;

import com.ledger.api.usecase.ledger.dto.RecordLedgerEventAppRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

/** 원장에 기록할 업무 이벤트 하나. */
@Schema(description = "원장 이벤트")
public record LedgerEventWebRequest(
        @Schema(example = "DEPOSIT_RESERVED", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "eventType은 필수입니다.")
        String eventType,

        @Schema(description = "같은 (eventType, eventId) 는 한 번만 기록된다", example = "order:1",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "eventId는 필수입니다.")
        @Size(max = 100, message = "eventId는 100자 이하여야 합니다.")
        String eventId,

        @Schema(example = "order:1", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "referenceId는 필수입니다.")
        @Size(max = 100, message = "referenceId는 100자 이하여야 합니다.")
        String referenceId,

        @Schema(description = "업무상 발생 시각", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "effectiveAt은 필수입니다.")
        OffsetDateTime effectiveAt,

        @Schema(example = "10000", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "amount는 필수입니다.")
        @PositiveOrZero(message = "amount는 0 이상이어야 합니다.")
        Long amount,

        @Schema(description = "판매수수료(PURCHASE_CONFIRMED) 또는 PG 수수료(*_SETTLEMENT_*)")
        Long fee,

        @Schema(description = "판매자 회원 id (PURCHASE_CONFIRMED)")
        Long sellerId,

        @Schema(description = "구매자 회원 id (예치금 관련, 계좌이체 결제 취소)")
        Long buyerId,

        @Size(max = 200, message = "memo는 200자 이하여야 합니다.")
        String memo
) {
    public RecordLedgerEventAppRequest toAppRequest() {
        return new RecordLedgerEventAppRequest(eventType, eventId, referenceId, effectiveAt.toInstant(), amount, fee,
                sellerId, buyerId, memo);
    }
}
