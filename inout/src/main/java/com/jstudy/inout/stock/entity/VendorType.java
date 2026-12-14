package com.jstudy.inout.stock.entity;

/**
 * 입고처 종류. 협력사(SUPPLIER)에서는 사 오고(구매 발주), 자체 공장(FACTORY)에는 만들어 달라고 한다(생산 요청).
 * 둘 다 "들어올 예정 → 도착 → 입고 검수 → 본사 재고 +" 흐름은 같다.
 */
public enum VendorType {
    SUPPLIER("협력사"),
    FACTORY("자체 공장");

    private final String label;

    VendorType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
