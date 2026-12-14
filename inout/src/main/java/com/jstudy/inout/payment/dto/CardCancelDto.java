package com.jstudy.inout.payment.dto;

import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.payment.entity.CardCancelStatus;
import com.jstudy.inout.payment.entity.CardCharge;
import com.jstudy.inout.payment.entity.CardChargeCancel;
import com.jstudy.inout.payment.entity.DepositHistory;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.domain.Page;

import java.time.LocalDateTime;
import java.util.List;

/** 카드 충전 취소(환불) 요청 */
public class CardCancelDto {

    /** 점주의 취소 요청 */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Request {
        private Long amount;
        private String reason;
    }

    /** 본사의 반려 */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Reject {
        private String reason;
    }

    /** 취소 요청 한 건 (점주·본사 공용. currentBalance는 본사 목록에서만 채운다) */
    @Getter
    @Builder
    public static class Item {
        private Long id;
        private String orderId;
        private String storeName;
        private String requesterName;
        private Long amount;
        private String reason;
        private CardCancelStatus status;
        private String rejectReason;
        private String failMessage;
        private String processorName;
        private LocalDateTime createdAt;
        private LocalDateTime processedAt;
        /** 원래 카드 결제 */
        private Long chargeAmount;
        private Long chargeCancelledAmount;
        private String cardNumber;
        private LocalDateTime approvedAt;
        /** 그 매장의 지금 예치금 잔액 — 승인하면 이만큼에서 빠진다 */
        private Long currentBalance;

        public static Item of(CardChargeCancel c, Long currentBalance) {
            CardCharge charge = c.getCardCharge();
            return Item.builder()
                    .id(c.getId())
                    .orderId(charge.getOrderId())
                    .storeName(c.getStore().getName())
                    .requesterName(UserDisplayNames.displayName(c.getRequester()))
                    .amount(c.getAmount())
                    .reason(c.getReason())
                    .status(c.getStatus())
                    .rejectReason(c.getRejectReason())
                    .failMessage(c.getFailMessage())
                    .processorName(c.getProcessor() != null ? UserDisplayNames.displayName(c.getProcessor()) : null)
                    .createdAt(c.getCreatedAt())
                    .processedAt(c.getProcessedAt())
                    .chargeAmount(charge.getAmount())
                    .chargeCancelledAmount(charge.getCancelledAmount())
                    .cardNumber(charge.getCardNumber())
                    .approvedAt(charge.getApprovedAt())
                    .currentBalance(currentBalance)
                    .build();
        }
    }

    /** 점주 화면의 카드 충전 한 건과 그 취소 요청들 */
    @Getter
    @Builder
    public static class ChargeItem {
        private String orderId;
        private Long amount;
        private Long cancelledAmount;
        /** 아직 취소하지 않은 금액 */
        private Long cancellableAmount;
        private String method;
        private String cardNumber;
        private LocalDateTime approvedAt;
        private String receiptUrl;
        /** 끝나지 않은 취소 요청이 있으면 새로 요청할 수 없다 */
        private boolean cancelPending;
        private List<Item> cancels;

        public static ChargeItem of(CardCharge c, List<Item> cancels) {
            return ChargeItem.builder()
                    .orderId(c.getOrderId())
                    .amount(c.getAmount())
                    .cancelledAmount(c.getCancelledAmount())
                    .cancellableAmount(c.cancellableAmount())
                    .method(c.getMethod())
                    .cardNumber(c.getCardNumber())
                    .approvedAt(c.getApprovedAt())
                    .receiptUrl(c.getReceiptUrl())
                    .cancelPending(cancels.stream().anyMatch(i -> i.getStatus().isActive()))
                    .cancels(cancels)
                    .build();
        }
    }

    /** 예치금이 움직인 한 번 (승인 때 뺀 것 / 결제사 거절로 되돌린 것) */
    @Getter
    @Builder
    public static class DepositStep {
        private LocalDateTime at;
        private Long amount;
        /** 이 거래 뒤 매장 잔액 */
        private Long balanceAfter;

        public static DepositStep of(DepositHistory h) {
            return h == null ? null : DepositStep.builder()
                    .at(h.getCreatedAt()).amount(h.getAmount()).balanceAfter(h.getBalanceAfter()).build();
        }
    }

    /** 본사 상세: 요청 한 건과 처리 과정 */
    @Getter
    @Builder
    public static class Detail {
        private Item item;
        /** 원래 카드 결제의 영수증 */
        private String receiptUrl;
        /** 본사가 승인한 때 (예치금을 뺀 때) */
        private LocalDateTime cancelApprovedAt;
        private DepositStep deducted;
        /** 결제사에 취소를 보낸 횟수 (응답을 못 받아 다시 누르면 늘어난다) */
        private int gatewayAttempts;
        private LocalDateTime lastAttemptAt;
        /** 결제사 응답을 받지 못한 마지막 사유 */
        private String lastAttemptError;
        /** 결제사가 취소를 마친 때와 그 취소 거래 번호 */
        private LocalDateTime canceledAt;
        private String transactionKey;
        /** 결제사가 거절했을 때 */
        private String failCode;
        private DepositStep reverted;
        /** 같은 카드 결제의 다른 취소 요청들 */
        private List<Item> others;
    }

    /** 본사 목록 */
    @Getter
    @Builder
    public static class AdminList {
        /** 승인을 기다리는 요청 수 */
        private long requestedCount;
        /** 결제사 응답을 받지 못해 다시 승인해야 하는 요청 수 */
        private long cancellingCount;
        private Page<Item> items;
    }
}
