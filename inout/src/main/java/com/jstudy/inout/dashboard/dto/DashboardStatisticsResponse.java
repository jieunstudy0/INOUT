package com.jstudy.inout.dashboard.dto;

import java.util.List;

/** 본사 대시보드 그래프 */
public record DashboardStatisticsResponse(List<MonthlyTrend> monthlyTrends,
                                          List<StoreFrequency> storeFrequencies,
                                          List<ItemConsumption> topConsumedItems) {

    /** month: 2026-12 */
    public record MonthlyTrend(String month, long totalAmount) {}

    public record StoreFrequency(String storeName, long orderCount) {}

    public record ItemConsumption(String itemName, String unit, long totalConsumed) {}
}
