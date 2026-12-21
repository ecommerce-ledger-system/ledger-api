package com.ledger.api.usecase.ledger.impl;

import com.ledger.api.ledger.application.LedgerService;
import com.ledger.api.usecase.ledger.RegisterMemberAccountUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 회원 예치금 계정 생성 유스케이스 구현. 트랜잭션 경계가 여기에 있다. */
@Service
public class RegisterMemberAccountUseCaseImpl implements RegisterMemberAccountUseCase {

    private final LedgerService ledgerService;

    public RegisterMemberAccountUseCaseImpl(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @Override
    @Transactional
    public void register(long memberId) {
        ledgerService.ensureMemberAccount(memberId);
    }
}
