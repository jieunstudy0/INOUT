package com.jstudy.inout.order.dto;

import java.util.List;

public record BulkOrderRequest(List<Pick> orders) {

    /** quantityKey: 목록에서 받은 값 그대로. 그사이 점주가 수량을 바꿨으면 그 발주만 승인하지 않는다 */
    public record Pick(Long orderId, String quantityKey) {
    }
}
