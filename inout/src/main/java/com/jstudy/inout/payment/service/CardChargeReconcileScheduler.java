package com.jstudy.inout.payment.service;

import com.jstudy.inout.payment.entity.CardCharge;
import com.jstudy.inout.payment.gateway.PaymentGateway;
import com.jstudy.inout.payment.gateway.PaymentGatewayException;
import com.jstudy.inout.payment.gateway.PaymentLookup;
import com.jstudy.inout.payment.repository.CardChargeRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * '승인 중'에서 멈춘 카드 충전을 결제사 기록으로 마무리한다 (10분마다).
 * 결제사 응답을 받지 못한 채 점주가 창을 닫으면, 카드에서는 돈이 나갔는데 예치금은 그대로일 수 있다.
 *
 * <pre>
 * - 기록을 조회만 한다. 승인을 새로 보내지 않는다 — 점주가 떠난 뒤에 카드에서 돈이 빠져나가면 안 된다
 * - 트랜잭션을 걸지 않는다. 결제사 응답을 기다리는 동안 DB 연결을 잡지 않고, DB 단계는 {@link CardChargeTxService}가 나눠 한다
 * - 점주가 같은 순간 다시 확인해도 {@link CardChargeTxService#complete}가 주문을 잠그고 상태를 봐서 한 번만 충전한다
 * </pre>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CardChargeReconcileScheduler {

    /** 결제사 응답은 길어야 60초 기다린다. 아직 처리 중인 요청과 겹치지 않게 넉넉히 둔다 */
    static final long WAIT_MINUTES = 10;
    /** 결제사가 연달아 응답하지 않으면 장애로 보고 이번 차례를 멈춘다 */
    static final int MAX_FAILURES_IN_A_ROW = 3;

    private final CardChargeRepository cardChargeRepository;
    private final CardChargeTxService tx;
    private final PaymentGateway gateway;

    @Scheduled(cron = "0 5/10 * * * ?", zone = "Asia/Seoul")
    public void reconcileStuck() {
        reconcileBefore(LocalDateTime.now().minusMinutes(WAIT_MINUTES));
    }

    /** @return 완료나 실패로 마무리한 주문 수 */
    public int reconcileBefore(LocalDateTime before) {
        List<CardCharge> stuck = cardChargeRepository.findStuckConfirming(before);
        int closed = 0;
        int failuresInARow = 0;
        for (CardCharge charge : stuck) {
            try {
                if (reconcile(charge)) {
                    closed++;
                }
                failuresInARow = 0;
            } catch (PaymentGatewayException e) {
                log.warn("[카드 결제] 멈춘 주문 조회 실패, 다음 차례에 다시 확인: orderId={}, code={}", charge.getOrderId(), e.getCode());
                // 결제사가 답은 한 것(그런 결제 없음 등)은 장애로 세지 않는다
                failuresInARow = e.isDeclined() ? 0 : failuresInARow + 1;
                if (failuresInARow >= MAX_FAILURES_IN_A_ROW) {
                    break;
                }
            } catch (RuntimeException e) {
                // 한 건이 실패해도 나머지는 계속한다. 주문은 '승인 중'으로 남아 다음 차례에 다시 시도한다
                log.error("[카드 결제] 멈춘 주문 마무리 실패: orderId={}", charge.getOrderId(), e);
            }
        }
        if (!stuck.isEmpty()) {
            log.info("[카드 결제] '승인 중'에 멈춘 주문 {}건 중 {}건을 마무리했습니다.", stuck.size(), closed);
        }
        return closed;
    }

    private boolean reconcile(CardCharge charge) {
        String orderId = charge.getOrderId();
        Optional<PaymentLookup> found = gateway.lookup(charge.getPaymentKey());
        if (found.isEmpty()) {
            return false;
        }
        PaymentLookup p = found.get();
        if (!orderId.equals(p.orderId())) {
            log.error("[카드 결제] 결제사 기록의 주문번호가 다름 — 본사 확인 필요: orderId={}", orderId);
            return false;
        }
        if (p.approved()) {
            if (p.totalAmount() != charge.getAmount()) {
                log.error("[카드 결제] 승인 금액이 주문 금액과 다름 — 본사 확인 필요: orderId={}, 주문={}, 승인={}",
                        orderId, charge.getAmount(), p.totalAmount());
                return false;
            }
            tx.complete(orderId, p.approval());
            return true;
        }
        if (p.neverPaid()) {
            tx.fail(orderId, "PAYMENT_" + p.status(), "결제가 끝나지 않았습니다. 카드에서 돈은 빠져나가지 않았습니다.");
            return true;
        }
        if (p.fullyCanceled()) {
            // 예치금에 더하지 못해 결제를 취소한 뒤, 실패로 남기기 전에 서버가 멈춘 경우
            tx.fail(orderId, "PAYMENT_CANCELED", "예치금에 더하지 못해 결제를 취소했습니다.");
            return true;
        }
        log.warn("[카드 결제] 아직 결과가 정해지지 않은 주문: orderId={}, 결제사 상태={}", orderId, p.status());
        return false;
    }
}
