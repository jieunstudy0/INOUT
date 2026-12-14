package com.jstudy.inout.payment.dto;

import com.jstudy.inout.payment.entity.CardCharge;
import com.jstudy.inout.payment.entity.CardChargeStatus;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

public class CardChargeDto {

    /** 카드 충전 주문 만들기 */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class PrepareRequest {
        private Long amount;
        /** 직원의 예치금 충전 요청에서 시작했으면 그 요청 번호 */
        private Long changeRequestId;
    }

    /** 결제창을 열 때 필요한 값. clientKey가 null이면 가짜 결제(개발 환경)라 결제창 없이 바로 승인한다 */
    @Getter
    @Builder
    public static class Prepared {
        private String orderId;
        private Long amount;
        private String orderName;
        private String customerName;
        private String clientKey;
    }

    /** 결제창에서 돌아온 값 (성공 주소의 paymentKey·orderId·amount) */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class ConfirmRequest {
        private String paymentKey;
        private String orderId;
        private Long amount;
    }

    /** 결제창에서 실패·취소로 돌아온 값 */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class FailRequest {
        private String code;
        private String message;
    }

    @Getter
    @Builder
    public static class Result {
        private String orderId;
        private Long amount;
        private CardChargeStatus status;
        private String method;
        private String cardNumber;
        private LocalDateTime approvedAt;
        private String receiptUrl;
        private String failMessage;
        /** 실패 까닭. CHARGE_FAILED·AMOUNT_MISMATCH는 승인 뒤 결제를 취소한 것, CANCEL_FAILED는 취소도 못 해 돈이 나간 채다 */
        private String failCode;
        /** 지금 매장 예치금 잔액 */
        private Long balance;
        /** 직원의 충전 요청과 연결됐는지 */
        private boolean linkedRequest;
        private LocalDateTime createdAt;

        public static Result of(CardCharge c, Long balance) {
            return Result.builder()
                    .orderId(c.getOrderId())
                    .amount(c.getAmount())
                    .status(c.getStatus())
                    .method(c.getMethod())
                    .cardNumber(c.getCardNumber())
                    .approvedAt(c.getApprovedAt())
                    .receiptUrl(c.getReceiptUrl())
                    .failMessage(c.getFailMessage())
                .failCode(c.getFailCode())
                    .balance(balance)
                    .linkedRequest(c.getChangeRequestId() != null)
                    .createdAt(c.getCreatedAt())
                    .build();
        }
    }
}
