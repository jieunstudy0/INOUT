package com.jstudy.inout.order.entity;

/**
 * 발주 종류.
 * <ul>
 *   <li>STORE_ORDER — 매장이 본사에 올리는 발주. 본사 재고가 매장으로 나간다 (점주 결제 → 본사 승인 → 매장 수령 확인)</li>
 *   <li>HQ_PURCHASE — 본사가 협력사에 내는 구매 발주(AI 발주 초안). 협력사 물건이 본사 창고로 들어온다 (본사 승인 → 입고)</li>
 * </ul>
 * 예전에는 "모든 품목이 AI 제안이면 본사 구매"로 추측해 여러 클래스가 각자 판별했다. 이제 발주에 종류를 적어 두고 한 곳에서 판별한다.
 */
public enum OrderType {
    STORE_ORDER,
    HQ_PURCHASE
}
