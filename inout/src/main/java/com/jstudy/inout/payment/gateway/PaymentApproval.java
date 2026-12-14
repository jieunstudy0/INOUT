package com.jstudy.inout.payment.gateway;

import java.time.LocalDateTime;

/** 결제사가 승인한 결과 중 저장·화면에 쓰는 것 */
public record PaymentApproval(long totalAmount, String method, String cardNumber,
                              LocalDateTime approvedAt, String receiptUrl) {
}
