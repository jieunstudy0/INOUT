package com.jstudy.inout.notification.entity;

/** 알림 종류. 화면에서 아이콘·분류에 쓴다. */
public enum NotificationType {
    // 발주·배송
    ORDER_REQUESTED,
    ORDER_APPROVED,
    ORDER_REJECTED,
    /** 배송 출발, 도착 예정일 변경 */
    DELIVERY_SHIPPED,
    /** 배송이 도착해 수령 확인할 차례 (매장으로) */
    DELIVERY_ARRIVED(true),
    /** 매장이 덜 받았다고 수령 확인함 (본사로) */
    RECEIPT_SHORTAGE,
    /** 본사가 부족분을 보충 발송함 (매장으로) */
    SHORTAGE_RESENT,
    /** 점주가 예치금 충전을 신청함 (본사에게) */
    DEPOSIT_CHARGE_REQUESTED,
    /** 본사가 예치금 충전 신청을 승인(조정 포함)·반려함 (신청한 점주에게) */
    DEPOSIT_CHARGE_DECIDED,
    /** 점주가 카드 충전 취소를 요청함 (본사에게) */
    CARD_CANCEL_REQUESTED,
    /** 본사가 카드 충전 취소를 승인·반려함, 또는 결제사가 거절함 (요청한 점주에게) */
    CARD_CANCEL_DECIDED,
    /** 이메일 가입 신청 (본사에게) */
    SIGNUP_REQUESTED,
    /** 매장 재고가 안전재고 이하로 내려간 순간 (매장으로) */
    STOCK_LOW(true),
    // 매장 재고 실사
    STOCK_COUNT_READY,
    STOCK_COUNT_SUBMITTED,
    STOCK_COUNT_APPLIED,
    STOCK_COUNT_REJECTED,
    // 연차
    LEAVE_REQUESTED,
    LEAVE_DECIDED,
    // 근로계약서
    /** 계약서를 작성하거나 확인·서명해 달라는 알림 */
    CONTRACT_TODO,
    /** 체결·취소처럼 결과를 알리는 알림 */
    CONTRACT_RESULT,
    // 수정 요청
    CHANGE_REQUEST_CREATED,
    CHANGE_REQUEST_UPDATED;

    /** 휴대폰 알림으로도 보내는가. 바로 움직여야 하는 것만 켠다 (모두 보내면 알림을 꺼 버린다) */
    private final boolean push;

    NotificationType() {
        this(false);
    }

    NotificationType(boolean push) {
        this.push = push;
    }

    public boolean isPush() {
        return push;
    }
}
