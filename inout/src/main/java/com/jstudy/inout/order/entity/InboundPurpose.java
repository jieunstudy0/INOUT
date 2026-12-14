package com.jstudy.inout.order.entity;

/** 본사 입고 요청을 왜 내는지 (입고 요청 작성에서 고른다). 화면 글자는 label */
public enum InboundPurpose {
    REGULAR("정기 보충"),
    NEW_ITEM("신상품 첫 입고"),
    PROMOTION("행사·시즌 물량"),
    URGENT("긴급 보충");

    private final String label;

    InboundPurpose(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
