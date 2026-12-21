package com.ledger.api.usecase.ledger.impl;

import com.ledger.api.ledger.application.LedgerPeriodService;
import com.ledger.api.usecase.ledger.ResetLedgerUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 원장 초기화 유스케이스 구현. 트랜잭션 경계가 여기에 있다. */
@Service
public class ResetLedgerUseCaseImpl implements ResetLedgerUseCase {

    private final LedgerPeriodService ledgerPeriodService;

    public ResetLedgerUseCaseImpl(LedgerPeriodService ledgerPeriodService) {
        this.ledgerPeriodService = ledgerPeriodService;
    }

    @Override
    @Transactional
    public void reset() {
        ledgerPeriodService.deleteAll();
    }
}
