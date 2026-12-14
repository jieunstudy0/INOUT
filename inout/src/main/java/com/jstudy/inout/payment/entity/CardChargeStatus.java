package com.jstudy.inout.payment.entity;

/**
 * 카드 충전 주문의 진행 상태.
 * READY: 주문만 만들었다 (결제창 전) → CONFIRMING: 결제창에서 돌아와 결제사에 승인을 요청하는 중
 * → DONE: 결제가 승인되고 예치금에 더했다 / FAILED: 결제하지 못했거나 승인 뒤 반영에 실패해 결제를 취소했다
 */
public enum CardChargeStatus {
    READY, CONFIRMING, DONE, FAILED
}
