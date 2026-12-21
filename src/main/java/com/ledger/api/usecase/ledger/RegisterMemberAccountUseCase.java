package com.ledger.api.usecase.ledger;

/**
 * 회원 예치금 계정을 만드는 유스케이스. backend 가 회원 가입 때 내부 API 로 부른다. 이미 있으면 아무것도 하지 않는다.
 */
public interface RegisterMemberAccountUseCase {

    void register(long memberId);
}
