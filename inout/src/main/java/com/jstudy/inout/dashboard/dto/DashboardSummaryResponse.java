package com.jstudy.inout.dashboard.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class DashboardSummaryResponse {

    private String userName;
    private String storeName;

    private long todayNewOrderCount;
    private long lowStockCount;
    private long todayOrderAmount;

    private long normalStockCount;
    private long outOfStockCount;
    private long totalActiveStockCount;

    private long completedOrderCount;
    private long rejectedOrderCount;
    private long totalOrderCount;

    /** 아래 세 숫자는 바로 처리할 일이라 저장해 두지 않고 부를 때마다 센다 (DashboardService) */
    private long waitingInquiryCount;
    /** 답변 대기 문의 중 AI 초안이 있는 것 */
    private long aiDraftInquiryCount;
    /** 품목이 남은 부분 처리 발주 */
    private long undecidedOrderCount;

    private long aiSuggestedPendingOrderCount;
}
