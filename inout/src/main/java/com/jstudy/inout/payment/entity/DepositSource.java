package com.jstudy.inout.payment.entity;

import java.util.Objects;

/**
 * 예치금 거래의 원래 건. 거래를 남기는 모든 메서드가 필수로 받는다 — 새 코드가 원래 건을 빠뜨리면 컴파일이 안 된다.
 *
 * @param type    원래 건의 종류
 * @param id      원래 건의 번호 (직접 지급은 null)
 * @param orderId 이 거래가 이어진 발주. 같은 발주에서 오간 다른 거래를 찾는 데 쓴다 (related_order_id)
 */
public record DepositSource(DepositSourceType type, Long id, Long orderId) {

    public DepositSource {
        Objects.requireNonNull(type, "예치금 거래의 원래 건 종류가 필요합니다");
    }

    public static DepositSource manual() {
        return new DepositSource(DepositSourceType.MANUAL, null, null);
    }

    public static DepositSource chargeRequest(Long chargeRequestId) {
        return new DepositSource(DepositSourceType.CHARGE_REQUEST, Objects.requireNonNull(chargeRequestId), null);
    }

    public static DepositSource cardCharge(Long cardChargeId) {
        return new DepositSource(DepositSourceType.CARD_CHARGE, Objects.requireNonNull(cardChargeId), null);
    }

    public static DepositSource cardCancel(Long cardChargeCancelId) {
        return new DepositSource(DepositSourceType.CARD_CANCEL, Objects.requireNonNull(cardChargeCancelId), null);
    }

    public static DepositSource orderPayment(Long orderId) {
        return ofOrder(DepositSourceType.ORDER_PAYMENT, orderId);
    }

    public static DepositSource orderChange(Long orderId) {
        return ofOrder(DepositSourceType.ORDER_CHANGE, orderId);
    }

    public static DepositSource orderCancel(Long orderId) {
        return ofOrder(DepositSourceType.ORDER_CANCEL, orderId);
    }

    public static DepositSource orderReject(Long orderId) {
        return ofOrder(DepositSourceType.ORDER_REJECT, orderId);
    }

    public static DepositSource orderStockShort(Long orderId) {
        return ofOrder(DepositSourceType.ORDER_STOCK_SHORT, orderId);
    }

    /** 발주 번호가 원래 건인 거래 (품목 반려·배송 신고는 따로) */
    public static DepositSource ofOrder(DepositSourceType type, Long orderId) {
        return new DepositSource(type, Objects.requireNonNull(orderId), orderId);
    }

    public static DepositSource orderItem(Long orderId, Long orderDetailId) {
        return new DepositSource(DepositSourceType.ORDER_ITEM, Objects.requireNonNull(orderDetailId), Objects.requireNonNull(orderId));
    }

    public static DepositSource deliveryIssue(Long orderId, Long changeRequestId) {
        return new DepositSource(DepositSourceType.DELIVERY_ISSUE, Objects.requireNonNull(changeRequestId), Objects.requireNonNull(orderId));
    }
}
