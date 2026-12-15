package com.jstudy.inout.payment.entity;

/**
 * 예치금 거래가 어디서 생겼는지(원래 건의 종류). 거래 내역의 source_type 칸에 이름 그대로 저장한다.
 * 설명 글은 사람이 읽는 글일 뿐이고, 상세 화면은 이 칸과 source_id로 원래 건을 찾는다.
 */
public enum DepositSourceType {
    /** 본사가 신청 없이 직접 지급·환불했다. 원래 건이 없다 */
    MANUAL,
    /** 점주의 충전 신청을 본사가 승인했다. source_id = 충전 신청 번호 */
    CHARGE_REQUEST,
    /** 점주가 카드로 충전했다. source_id = 카드 결제 번호 (주문번호 DEP-…가 아닌 표의 번호) */
    CARD_CHARGE,
    /** 카드 충전 취소 때 뺀 돈이나, 결제사가 거절해 되돌린 돈. source_id = 카드 충전 취소 요청 번호 */
    CARD_CANCEL,
    /*
     * 발주에서 생긴 돈. source_id = 발주 번호 (품목 반려만 발주 품목 번호). 무엇 때문인지까지 나눠 두어,
     * 상세 화면의 한 줄 요약도 설명 글의 단어("반려", "수량 변경")를 읽지 않는다.
     */
    /** 발주 결제 (점주가 직원 발주를 승인하거나 직접 발주하며 결제) */
    ORDER_PAYMENT,
    /** 결제한 발주의 수량을 바꿔 생긴 차액 (결제면 늘림, 환불이면 줄임) */
    ORDER_CHANGE,
    /** 결제한 발주를 취소해 환불 */
    ORDER_CANCEL,
    /** 본사가 발주 전체를 반려해 환불 */
    ORDER_REJECT,
    /** 본사 재고가 모자라 발주가 자동 취소되어 환불 */
    ORDER_STOCK_SHORT,
    /** 칸이 생기기 전 발주 환불인데 설명 글로 이유까지는 알 수 없었다 (발주는 안다) */
    ORDER,
    /** 발주 품목 하나를 본사가 반려해 부분 환불. source_id = 발주 품목 번호 */
    ORDER_ITEM,
    /** 수량 부족·파손·오배송 신고를 본사가 확인해 환불했다. source_id = 신고(현장 요청) 번호 */
    DELIVERY_ISSUE,
    /** 이 칸이 생기기 전 기록인데, 설명 글로도 원래 건을 찾지 못했다. 추측해서 다른 종류로 적지 않는다 */
    UNKNOWN
}
