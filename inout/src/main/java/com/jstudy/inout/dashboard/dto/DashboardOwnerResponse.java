package com.jstudy.inout.dashboard.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class DashboardOwnerResponse {

    private String ownerName;
    private String storeName;
    private Long storeId;
    private long depositBalance;
    /** 점주가 결제할 직원 기안과 그 금액 합계. 잔액에서 빼면 '모두 결제하면 남는 금액'이다 */
    private long draftCount;
    private long draftAmount;
    /** 이번 달·지난달에 본사로 보낸 발주 금액 (결제 전 기안, 취소·반려 제외) */
    private long monthOrderAmount;
    private long lastMonthOrderAmount;
    /** 본사 승인을 기다리는 발주 */
    private long pendingOrderCount;
    private long readyDeliveryCount;
    private long shippingDeliveryCount;
    /** 오늘 도착한 배송 */
    private long arrivedTodayCount;
}
