package com.jstudy.inout.order.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import com.jstudy.inout.order.entity.OrderStatus;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class OrderAdminResponse {
    private Long orderRequestId;
    private String storeName;
    private String employeeName;
    private LocalDateTime requestDate;
    private OrderStatus status;
    private Long totalPrice;
    private String representativeItemName;
    private Integer itemCount;
    /** 화면이 본 품목·수량. 승인·반려할 때 그대로 돌려보낸다 */
    private String quantityKey;
    /** 배송 요청 기한 (정하지 않았으면 null) */
    private LocalDate deliveryDueDate;
    /** STORE_ORDER(매장 발주) / HQ_PURCHASE(본사 구매 = 입고) */
    private com.jstudy.inout.order.entity.OrderType orderType;
}
