package com.jstudy.inout.delivery.dto;

import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Getter;

/**
 * 본사 [발주·배송 → 수령 확인] 한 줄: 매장이 수령 확인한 배송 한 건과 품목별 발주·수령 수량.
 */
@Getter
@Builder
public class HqReceiptDto {

    private Long deliveryId;
    private Long orderId;
    private String storeName;
    /** 발주를 올린 사람 */
    private String requestUserName;
    /** 수령 확인을 누른 사람 (같은 매장 직원·점주 중 누구든) */
    private String receivedByName;
    private LocalDateTime receivedAt;
    private LocalDateTime shippedAt;
    private LocalDateTime deliveredAt;
    private String carrier;
    private String trackingNumber;

    private int itemCount;
    /** 아직 다 받지 못한 품목 수 (받은 수량 + 환불한 수량 < 발주 수량, 보충 중인 것 포함) */
    private int shortItemCount;
    /** 아직 보충 발송하지 않은 부족이 남은 품목 수 — 0보다 크고 보충 중이 아니면 [부족분 보충 발송]을 할 수 있다 */
    private int resendableItemCount;
    /** 본사가 부족분을 보충 발송했고 매장이 아직 받지 않았으면 그 발송 시각, 아니면 null */
    private LocalDateTime resendShippedAt;
    private int orderedTotal;
    private int receivedTotal;

    /** 이 발주에 들어온 배송 이상 신고 수 / 그중 처리 안 된 수 */
    private int issueCount;
    private int openIssueCount;

    private List<Line> lines;

    @Getter
    @Builder
    public static class Line {
        private Long orderDetailId;
        private Long itemId;
        private String itemName;
        private String imageUrl;
        private String unitDescription;
        private int orderedQty;
        /** 발주할 때의 단가 */
        private Long unitPrice;
        /** 매장이 받았다고 적은 수량 (보충분 수령 포함). 수량 기록 기능 전에 수령 확인한 배송은 null (기록 없음) */
        private Integer receivedQty;
        /** 보충 발송 중인 수량 */
        private int resendPendingQty;
        /** 지금까지 보충 발송한 수량 합계 */
        private int resentQty;
        /** 예치금으로 환불한 수량 합계 */
        private int refundedQty;
        /** 아직 보충 발송하지 않은 부족 수량 (발주 - 받음 - 보충 중 - 환불) */
        private int remainingShortQty;
    }
}
