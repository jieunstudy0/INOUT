package com.jstudy.inout.payment.gateway;

import lombok.Getter;

/**
 * 결제사 호출 실패. declined=true면 결제사가 거절한 것(카드 한도 부족 등, 돈이 빠져나가지 않음),
 * false면 연결·응답 문제라 결제가 됐는지 알 수 없다.
 */
@Getter
public class PaymentGatewayException extends RuntimeException {

    private final String code;
    private final boolean declined;

    public PaymentGatewayException(String code, String message, boolean declined) {
        super(message);
        this.code = code;
        this.declined = declined;
    }
}
