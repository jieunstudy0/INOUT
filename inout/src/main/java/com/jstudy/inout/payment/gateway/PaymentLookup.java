package com.jstudy.inout.payment.gateway;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 결제사에 지금 남아 있는 결제 기록 (결제 조회 API).
 * 응답을 받지 못했거나 응답을 믿기 어려울 때, 실제로 승인·취소됐는지 이것으로 확인한다.
 *
 * @param orderId       결제사에 넘긴 우리 주문번호
 * @param status        결제사 상태 (토스: READY, IN_PROGRESS, DONE, CANCELED, PARTIAL_CANCELED, ABORTED, EXPIRED …)
 * @param balanceAmount 아직 취소하지 않은 금액
 * @param approval      승인된 결제면 그 정보 (승인 전이면 approvedAt 등이 비어 있다)
 * @param cancels       지금까지의 취소들 (오래된 것부터)
 */
public record PaymentLookup(String orderId, String status, long totalAmount, long balanceAmount,
                            PaymentApproval approval, List<Cancel> cancels) {

    public record Cancel(long cancelAmount, LocalDateTime canceledAt, String transactionKey) {
    }

    /** 승인이 끝났고 취소된 적 없는 결제 */
    public boolean approved() {
        return "DONE".equals(status);
    }

    /** 돈이 빠져나가지 않고 끝난 결제 (승인 전에 중단·만료) */
    public boolean neverPaid() {
        return "ABORTED".equals(status) || "EXPIRED".equals(status);
    }

    /** 승인됐다가 전액 취소된 결제 (돈이 돌아갔다) */
    public boolean fullyCanceled() {
        return "CANCELED".equals(status) && balanceAmount == 0;
    }

    /** 이 금액만큼 취소한 기록 중 가장 최근 것 */
    public PaymentCancelResult lastCancelOf(long amount) {
        for (int i = cancels.size() - 1; i >= 0; i--) {
            Cancel c = cancels.get(i);
            if (c.cancelAmount() == amount) {
                return new PaymentCancelResult(c.canceledAt(), c.transactionKey());
            }
        }
        return null;
    }
}
