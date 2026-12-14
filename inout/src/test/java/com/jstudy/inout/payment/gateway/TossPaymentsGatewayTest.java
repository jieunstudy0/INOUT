package com.jstudy.inout.payment.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 토스 오류 응답을 "거절(돈이 안 움직임)"과 "결과 모름"으로 나누는 규칙 */
class TossPaymentsGatewayTest {

    @Test
    @DisplayName("카드사·결제사가 분명히 거절한 4xx는 거절이다")
    void plainDeclines() {
        assertThat(TossPaymentsGateway.isDecline(403, "REJECT_CARD_COMPANY")).isTrue();
        assertThat(TossPaymentsGateway.isDecline(403, "NOT_CANCELABLE_PAYMENT")).isTrue();
        assertThat(TossPaymentsGateway.isDecline(404, "NOT_FOUND_PAYMENT")).isTrue();
    }

    @Test
    @DisplayName("같은 요청이 처리 중(409)이거나 이미 처리됐다는 응답은 거절이 아니다 — 돈이 움직였을 수 있다")
    void processingOrAlreadyDoneIsNotADecline() {
        assertThat(TossPaymentsGateway.isDecline(409, "IDEMPOTENT_REQUEST_PROCESSING")).isFalse();
        assertThat(TossPaymentsGateway.isDecline(400, "ALREADY_PROCESSED_PAYMENT")).isFalse();
        assertThat(TossPaymentsGateway.isDecline(400, "ALREADY_CANCELED_PAYMENT")).isFalse();
        assertThat(TossPaymentsGateway.isDecline(400, "DUPLICATED_REQUEST")).isFalse();
        assertThat(TossPaymentsGateway.isDecline(429, "TOO_MANY_REQUESTS")).isFalse();
    }

    @Test
    @DisplayName("5xx는 결과를 모르는 것이다")
    void serverErrorsAreUnknown() {
        assertThat(TossPaymentsGateway.isDecline(500, "FAILED_INTERNAL_SYSTEM_PROCESSING")).isFalse();
    }
}
