package com.ledger.api.usecase.ledger;

/**
 * 원장을 처음 상태로 되돌리는 유스케이스 (데모 데이터 초기화). 마감 기간, 거래·분개, 회원 예치금 계정을 지우고
 * 시스템 계정 잔액을 0 으로 만든다. backend 의 데모 데이터 API 가 내부 API 로 부른다.
 */
public interface ResetLedgerUseCase {

    void reset();
}
