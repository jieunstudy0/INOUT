package com.jstudy.inout.payment.entity;

import lombok.Getter;

@Getter
public enum TransactionType {
    CHARGE("예치금 충전"),
    PAYMENT("상품 결제(차감)"),
    REFUND("결제 취소 및 환불"),
    /** 카드로 충전한 돈을 카드 결제 취소로 돌려줌 (예치금에서 빠짐) */
    CARD_CANCEL("카드 충전 취소"),
    /** 결제사가 카드 취소를 거절해, 먼저 뺀 예치금을 되돌림 (새로 들어온 돈이 아니다) */
    CARD_CANCEL_REVERT("카드 취소 실패로 되돌림");

    private final String description;

    TransactionType(String description) {
        this.description = description;
    }
}