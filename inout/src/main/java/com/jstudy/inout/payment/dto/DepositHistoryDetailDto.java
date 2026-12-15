package com.jstudy.inout.payment.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 예치금 거래 한 건의 상세 (본사 거래 이력·점주 예치금 관리에서 목록을 누르면 보인다).
 * 거래 자체(금액·잔액·사람)와 함께, 이 돈이 어디서 왔는지(충전 신청·카드 결제·카드 취소·발주·배송 신고)를 찾아 보여 준다.
 */
public class DepositHistoryDetailDto {

    /** 돈이 생긴 곳의 종류 */
    public enum Source {
        CHARGE_REQUEST,   // 본사에 신청한 충전
        CARD_CHARGE,      // 점주가 카드로 바로 한 충전
        CARD_CANCEL,      // 카드 충전 취소 (예치금 차감·되돌림)
        ORDER,            // 발주 결제·환불
        DELIVERY_ISSUE,   // 배송 신고로 받은 환불
        MANUAL,           // 본사가 신청 없이 직접 지급·환불
        UNKNOWN           // 원래 건을 모름 (예전 기록이거나 원래 건이 지워짐). 추측하지 않는다
    }

    @Getter
    @Builder
    public static class Response {
        private Long id;
        private String type;
        private String typeLabel;
        /** 들어온 돈이면 true (충전·환불·취소 되돌림) */
        private boolean incoming;
        private long amount;
        /** 예전 기록은 거래 후 잔액이 없어 비어 있을 수 있다 */
        private Long balanceBefore;
        private Long balanceAfter;
        private String description;
        private LocalDateTime createdAt;
        private String storeName;
        /** 돈을 쓰거나 충전해 달라고 한 사람. 본사가 스스로 한 지급·환불이면 비어 있다 */
        private Person requester;
        private Person processor;
        /** 본사만 본다 */
        private String adminMemo;

        private Source source;
        /** 이 거래가 어떻게 이루어졌는지 한두 문장 */
        private String summary;
        /** 시간 순서. 이 거래는 current */
        private List<Step> steps;
        private List<Section> sections;
        /** 발주와 이어진 거래면 발주 품목 */
        private OrderInfo order;
        /** 같은 발주에서 오간 다른 예치금 거래 (이 거래 포함) */
        private List<Related> related;
    }

    @Getter
    @Builder
    public static class Person {
        private String name;
        /** 본사 관리자·점주·직원 */
        private String role;
    }

    @Getter
    @Builder
    public static class Step {
        private String label;
        private LocalDateTime at;
        private String actor;
        private String note;
        private boolean current;
    }

    @Getter
    @Builder
    public static class Section {
        private String title;
        private List<Row> rows;
    }

    @Getter
    @Builder
    public static class Row {
        private String label;
        private String value;
        /** 화면 안의 다른 페이지 주소 */
        private String link;
        /** 바깥 주소 (카드 영수증) */
        private String externalLink;
    }

    @Getter
    @Builder
    public static class OrderInfo {
        private Long id;
        private String statusLabel;
        private long totalPrice;
        private String link;
        private List<OrderLine> lines;
    }

    @Getter
    @Builder
    public static class OrderLine {
        private String itemName;
        private int quantity;
        private long unitPrice;
        private long subtotal;
        private String statusLabel;
        private Integer refundedQuantity;
        /** 이 거래와 직접 관련된 품목 (부분 환불·신고 품목) */
        private boolean focus;
    }

    @Getter
    @Builder
    public static class Related {
        private Long id;
        private String type;
        private String typeLabel;
        private boolean incoming;
        private long amount;
        private String description;
        private LocalDateTime createdAt;
        private boolean current;
    }
}
