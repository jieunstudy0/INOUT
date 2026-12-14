package com.jstudy.inout.payment.gateway;

import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 결제 키가 없는 개발·테스트 환경의 가짜 결제사. 결제창 없이 바로 승인한다.
 * paymentKey에 "fail"이 들어 있으면 카드사가 거절한 것처럼 실패한다 (실패 화면 확인용).
 * 취소는 사유에 "fail"이 들어 있으면 거절한다 (카드 충전 취소 실패 확인용).
 * 조회는 이 서버가 켜진 뒤 승인·취소한 결제만 기억한다 (다시 켜면 모르는 결제 → 빈 값).
 * 운영(prod)에서는 쓰지 않는다 — {@link PaymentGatewayConfig}.
 */
@Slf4j
public class FakePaymentGateway implements PaymentGateway {

    private final Map<String, PaymentLookup> payments = new ConcurrentHashMap<>();

    @Override
    public String clientKey() {
        return null;
    }

    @Override
    public PaymentApproval confirm(String paymentKey, String orderId, long amount) {
        if (paymentKey != null && paymentKey.contains("fail")) {
            throw new PaymentGatewayException("REJECT_CARD_COMPANY", "카드 한도가 부족합니다. (가짜 결제)", true);
        }
        log.info("[카드 결제] 가짜 결제 승인: orderId={}, amount={}", orderId, amount);
        PaymentApproval approval = new PaymentApproval(amount, "카드", "4330********123*", LocalDateTime.now(), null);
        payments.putIfAbsent(paymentKey, new PaymentLookup(orderId, "DONE", amount, amount, approval, List.of()));
        return approval;
    }

    @Override
    public PaymentCancelResult cancel(String paymentKey, String reason, Long cancelAmount, String idempotencyKey) {
        if (reason != null && reason.contains("fail")) {
            throw new PaymentGatewayException("NOT_CANCELABLE_PAYMENT", "취소할 수 없는 결제입니다. (가짜 결제)", true);
        }
        log.info("[카드 결제] 가짜 결제 취소: paymentKey={}, amount={}", paymentKey, cancelAmount == null ? "전액" : cancelAmount);
        PaymentCancelResult result = new PaymentCancelResult(LocalDateTime.now(), "fake_tx_" + idempotencyKey);
        payments.computeIfPresent(paymentKey, (k, p) -> {
            long amount = cancelAmount == null ? p.balanceAmount() : cancelAmount;
            List<PaymentLookup.Cancel> cancels = new ArrayList<>(p.cancels());
            cancels.add(new PaymentLookup.Cancel(amount, result.canceledAt(), result.transactionKey()));
            long left = p.balanceAmount() - amount;
            return new PaymentLookup(p.orderId(), left == 0 ? "CANCELED" : "PARTIAL_CANCELED", p.totalAmount(), left, p.approval(), List.copyOf(cancels));
        });
        return result;
    }

    @Override
    public Optional<PaymentLookup> lookup(String paymentKey) {
        return Optional.ofNullable(payments.get(paymentKey));
    }
}
