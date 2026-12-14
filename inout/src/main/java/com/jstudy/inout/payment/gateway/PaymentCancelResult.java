package com.jstudy.inout.payment.gateway;

import java.time.LocalDateTime;

/**
 * 결제사가 취소를 마쳤다는 답.
 * canceledAt: 결제사 기준 취소 시각, transactionKey: 이 취소 한 건의 거래 키 (토스 결제 조회의 cancels[].transactionKey).
 */
public record PaymentCancelResult(LocalDateTime canceledAt, String transactionKey) {
}
