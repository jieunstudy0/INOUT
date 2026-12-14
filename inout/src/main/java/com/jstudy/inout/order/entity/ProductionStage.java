package com.jstudy.inout.order.entity;

/** 자체 공장 생산 요청이 어디까지 왔는지. 본사 담당자가 공장 연락을 받고 [생산 시작]·[공장 출고]로 넘긴다 */
public enum ProductionStage {
    /** 요청만 냈고 공장이 아직 만들기 시작하지 않음 */
    WAITING("생산 대기"),
    /** 공장에서 만드는 중 */
    IN_PROGRESS("공장 생산 중"),
    /** 다 만들어 본사 창고로 보냄 (이때 배송이 시작된다) */
    SHIPPED("공장 출고");

    private final String label;

    ProductionStage(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
