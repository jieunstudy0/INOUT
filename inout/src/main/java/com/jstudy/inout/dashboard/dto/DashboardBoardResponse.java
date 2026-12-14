package com.jstudy.inout.dashboard.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 본사 대시보드에서 먼저 볼 것.
 *
 * @param oldestOrder    가장 오래 기다린 발주 승인 대기. 없으면 null (아래 둘도 같다)
 * @param oldestDelivery 가장 오래 기다린 출고 대기 배송
 * @param oldestIssue    가장 오래 기다린 배송 이상 신고
 * @param dueOrders      배송 요청 기한이 가깝거나 지났는데 아직 도착하지 않은 발주 (급한 것부터 몇 건)
 * @param dueOrderCount  그런 발주 전체 건수
 */
public record DashboardBoardResponse(Waiting oldestOrder, Waiting oldestDelivery, Waiting oldestIssue,
                                     List<DueOrder> dueOrders, long dueOrderCount) {

    /** since: 이때부터 기다렸다 */
    public record Waiting(Long orderId, String storeName, LocalDateTime since) {}

    /** stage: 지금 어디까지 왔는지 */
    public record DueOrder(Long orderId, String storeName, LocalDate dueDate, Stage stage) {}

    public enum Stage {
        /** 본사가 아직 승인하지 않음 */
        APPROVAL,
        /** 승인했지만 출고 전 */
        READY,
        SHIPPING
    }
}
