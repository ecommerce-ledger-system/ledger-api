package com.ledger.api.usecase.ledger.impl;

import com.ledger.api.common.exception.InvalidInputException;
import com.ledger.api.ledger.application.LedgerPostCommand;
import com.ledger.api.ledger.application.LedgerPostResult;
import com.ledger.api.ledger.application.LedgerService;
import com.ledger.api.ledger.domain.LedgerEventType;
import com.ledger.api.ledger.domain.PostingInput;
import com.ledger.api.usecase.ledger.RecordLedgerEventsUseCase;
import com.ledger.api.usecase.ledger.dto.RecordLedgerEventAppRequest;
import com.ledger.api.usecase.ledger.dto.RecordedLedgerEventAppResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * 업무 이벤트 기록 유스케이스 구현. 트랜잭션 경계가 여기에 있다 — 요청한 이벤트가 함께 커밋되거나 함께 롤백된다.
 *
 * <p>마감 분개와 역분개는 받지 않는다 (기간 마감, 역분개 API 로만 생긴다).
 */
@Service
public class RecordLedgerEventsUseCaseImpl implements RecordLedgerEventsUseCase {

    private static final Set<LedgerEventType> NOT_RECORDABLE = Set.of(LedgerEventType.CLOSING_ENTRY, LedgerEventType.REVERSAL);

    private final LedgerService ledgerService;

    public RecordLedgerEventsUseCaseImpl(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @Override
    @Transactional
    public List<RecordedLedgerEventAppResponse> record(List<RecordLedgerEventAppRequest> requests) {
        return requests.stream().map(this::recordOne).toList();
    }

    private RecordedLedgerEventAppResponse recordOne(RecordLedgerEventAppRequest request) {
        LedgerEventType eventType = LedgerEventType.from(request.eventType());
        if (NOT_RECORDABLE.contains(eventType)) {
            throw new InvalidInputException("기록할 수 없는 eventType 입니다. (" + eventType.name()
                    + ": 마감 분개는 기간 마감, 역분개는 역분개 API 로만 생긴다)");
        }
        PostingInput input = new PostingInput(request.amount(), request.fee(), request.sellerId(), request.buyerId(),
                null, null);
        String memo = request.memo() == null || request.memo().isBlank() ? null : request.memo().trim();
        LedgerPostResult result = ledgerService.post(new LedgerPostCommand(eventType, request.eventId(),
                request.referenceId(), request.effectiveAt(), input, memo));
        return new RecordedLedgerEventAppResponse(eventType.name(), request.eventId(), result.transaction().getId(),
                result.created());
    }
}
