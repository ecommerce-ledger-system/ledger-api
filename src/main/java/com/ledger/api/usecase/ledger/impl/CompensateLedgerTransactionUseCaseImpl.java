package com.ledger.api.usecase.ledger.impl;

import com.ledger.api.ledger.application.LedgerPostResult;
import com.ledger.api.ledger.application.LedgerService;
import com.ledger.api.usecase.ledger.CompensateLedgerTransactionUseCase;
import com.ledger.api.usecase.ledger.dto.LedgerTransactionAppResponse;
import com.ledger.api.usecase.ledger.dto.PostLedgerTransactionAppResponse;
import com.ledger.api.usecase.ledger.dto.ReverseLedgerTransactionAppRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 보상 역분개 유스케이스 구현. 트랜잭션 경계가 여기에 있다. */
@Service
public class CompensateLedgerTransactionUseCaseImpl implements CompensateLedgerTransactionUseCase {

    private final LedgerService ledgerService;

    public CompensateLedgerTransactionUseCaseImpl(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @Override
    @Transactional
    public PostLedgerTransactionAppResponse compensate(ReverseLedgerTransactionAppRequest request) {
        LedgerPostResult result = ledgerService.reverse(request.transactionId(), request.effectiveAt(), request.memo());
        LedgerTransactionAppResponse transaction = LedgerTransactionAppResponse
                .listOf(List.of(result.transaction()), ledgerService::findAccountsById).getFirst();
        return new PostLedgerTransactionAppResponse(transaction, result.created());
    }
}
