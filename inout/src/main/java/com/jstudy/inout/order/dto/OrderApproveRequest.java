package com.jstudy.inout.order.dto;

/** quantityKey: 발주 상세에서 받은 값 그대로 (매장 발주는 필수) */
public record OrderApproveRequest(String quantityKey) {
}
