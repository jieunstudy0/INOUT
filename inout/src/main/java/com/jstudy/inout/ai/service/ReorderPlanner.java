package com.jstudy.inout.ai.service;

/**
 * 본사 구매 발주 수량 계산.
 *
 * <p>목표 재고 = 안전재고 + 입고까지 걸리는 동안(리드타임) 매장으로 나갈 양.
 * 지금 재고가 목표에 못 미치는 만큼만 주문한다. 이미 창고에 있는 재고는 덜 산다.
 *
 * <p>AI가 낸 수량도 이 계산으로 확인한다. 계산상 필요 없는 상품은 빼고,
 * 계산값의 {@link #AI_MAX_MULTIPLIER}배를 넘는 수량은 계산값으로 바꾼다.
 */
final class ReorderPlanner {

    /** 발주 후 입고까지 걸리는 날 — 협력사가 정해지지 않은 상품의 기본값 (Vendor.DEFAULT_LEAD_TIME_DAYS와 같다) */
    static final int LEAD_TIME_DAYS = com.jstudy.inout.stock.entity.Vendor.DEFAULT_LEAD_TIME_DAYS;
    /** 최근 출고량을 세는 기간 */
    static final int DEMAND_WINDOW_DAYS = 7;
    /** AI 수량이 계산값보다 이만큼 넘게 크면 믿지 않는다 */
    static final int AI_MAX_MULTIPLIER = 2;

    private ReorderPlanner() {
    }

    /** 최근 출고량으로 본 리드타임 동안의 예상 출고량 (올림). 기본 리드타임 */
    static long leadTimeDemand(long recentShipped) {
        return leadTimeDemand(recentShipped, LEAD_TIME_DAYS);
    }

    /** 최근 7일 출고량을 하루 평균으로 나눠 리드타임 일수만큼 곱한다 (올림) */
    static long leadTimeDemand(long recentShipped, int leadTimeDays) {
        if (recentShipped <= 0 || leadTimeDays <= 0) {
            return 0;
        }
        return (recentShipped * leadTimeDays + DEMAND_WINDOW_DAYS - 1) / DEMAND_WINDOW_DAYS;
    }

    /** 주문할 수량 (기본 리드타임). 0이면 주문하지 않는다. */
    static int recommendQty(int currentStock, int safetyStock, long recentShipped) {
        return recommendQty(currentStock, safetyStock, recentShipped, LEAD_TIME_DAYS);
    }

    /** 주문할 수량 = (안전재고 + 리드타임 동안 나갈 양) − 지금 재고. 0이면 주문하지 않는다. */
    static int recommendQty(int currentStock, int safetyStock, long recentShipped, int leadTimeDays) {
        long target = (long) Math.max(safetyStock, 0) + leadTimeDemand(recentShipped, leadTimeDays);
        long need = target - Math.max(currentStock, 0);
        return (int) Math.min(Math.max(need, 0), Integer.MAX_VALUE);
    }

    /**
     * AI가 낸 수량을 계산값과 맞춰 본다.
     * @return 쓸 수량. 0이면 이 상품은 초안에서 뺀다.
     */
    static int checkAiQty(int aiQty, int plannedQty) {
        if (aiQty <= 0 || plannedQty <= 0) {
            return 0;
        }
        long max = (long) plannedQty * AI_MAX_MULTIPLIER;
        return aiQty > max ? plannedQty : aiQty;
    }

    /** 규칙 계산 근거 문구 */
    static String ruleReason(int currentStock, int safetyStock, long recentShipped, int qty) {
        return ruleReason(currentStock, safetyStock, recentShipped, LEAD_TIME_DAYS, qty);
    }

    static String ruleReason(int currentStock, int safetyStock, long recentShipped, int leadTimeDays, int qty) {
        return String.format("[규칙 계산] 재고 %d개 · 안전재고 %d개 · 최근 %d일 매장 출고 %d개 · 입고 %d일 → %d개 발주 제안",
                currentStock, safetyStock, DEMAND_WINDOW_DAYS, recentShipped, leadTimeDays, qty);
    }
}
