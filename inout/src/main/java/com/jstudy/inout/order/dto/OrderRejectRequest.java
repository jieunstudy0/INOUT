package com.jstudy.inout.order.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderRejectRequest {
    private String reason;
    /** 본사가 반려할 때만: 발주 상세에서 받은 값 그대로. 점주의 기안 반려는 쓰지 않는다 */
    private String quantityKey;
}
