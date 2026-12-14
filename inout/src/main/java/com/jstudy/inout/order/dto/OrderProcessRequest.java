package com.jstudy.inout.order.dto;

import com.jstudy.inout.order.entity.OrderDetailStatus;
import java.util.List;

/** quantityKey: 발주 상세에서 받은 값 그대로 (매장 발주는 필수) */
public record OrderProcessRequest(List<ItemStatusUpdate> items, String quantityKey) {

    /** reason: 매장 발주의 품목을 반려(REJECTED)하거나 대기(DELAYED)로 둘 때 필수. 매장에도 보인다 */
    public record ItemStatusUpdate(Long orderDetailId, OrderDetailStatus status, String reason) {
    }
}
