package com.jstudy.inout.payment.gateway;

import java.util.Optional;

/**
 * 카드 결제사 연결부. 실제는 토스페이먼츠({@link TossPaymentsGateway}),
 * 결제 키가 없는 개발·테스트 환경은 {@link FakePaymentGateway}를 쓴다 ({@link PaymentGatewayConfig}).
 */
public interface PaymentGateway {

    /** 결제창에 넣을 공개 키. 없으면(가짜 결제) null — 화면은 결제창 없이 바로 승인 단계로 간다 */
    String clientKey();

    /**
     * 결제 승인. 같은 주문번호로 두 번 불러도 한 번만 승인되게 주문번호를 멱등성 키로 보낸다.
     * 결제사가 거절하면 {@link PaymentGatewayException}(declined=true), 연결이 안 되면 declined=false.
     */
    PaymentApproval confirm(String paymentKey, String orderId, long amount);

    /**
     * 승인한 결제를 취소한다.
     * cancelAmount가 null이면 전액(승인 뒤 예치금 반영에 실패했을 때), 값이 있으면 그 금액만 일부 취소한다(점주의 카드 충전 취소).
     * idempotencyKey가 같으면 결제사가 한 번만 취소한다 — 응답을 못 받아 다시 요청해도 두 번 취소되지 않는다.
     * 거절은 {@link PaymentGatewayException}(declined=true), 결과를 알 수 없으면 declined=false.
     */
    PaymentCancelResult cancel(String paymentKey, String reason, Long cancelAmount, String idempotencyKey);

    /**
     * 결제사에 남은 결제 기록을 조회한다. 응답을 받지 못한 승인·취소를 다시 하기 전에, 또는 거절 응답을 믿기 전에
     * 실제로 처리됐는지 확인하는 데 쓴다.
     * 조회할 수 없는 결제사(가짜 결제가 모르는 결제 등)면 빈 값, 조회하다 실패하면 {@link PaymentGatewayException}.
     */
    Optional<PaymentLookup> lookup(String paymentKey);
}
