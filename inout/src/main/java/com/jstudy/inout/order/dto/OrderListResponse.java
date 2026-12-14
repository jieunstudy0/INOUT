package com.jstudy.inout.order.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.order.entity.OrderStatus;
import lombok.Builder;
import lombok.Getter;


@Getter
@Builder
public class OrderListResponse {
	
	 private Long orderRequestId;     
	 
	 private LocalDateTime requestDate; 
	 
	 private OrderStatus status; 
	 
	 private Long totalPrice;    
	 
	 private int itemCount;         
	 
	 private String representativeItemName; 

    /** 배송 요청 기한 (정하지 않았으면 null) */
    private LocalDate deliveryDueDate;

    /** 신청한 사람 */
    private String employeeName;

    /** 보고 있는 사람이 올린 발주인지 (내 기안만 취소할 수 있다) */
    private boolean mine;

    /** 배송 상태. 아직 배송이 만들어지지 않았으면 null */
    private DeliveryStatus deliveryStatus;
	 
}

