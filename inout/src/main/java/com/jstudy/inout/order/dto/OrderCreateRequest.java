package com.jstudy.inout.order.dto;

import java.time.LocalDate;
import java.util.List;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCreateRequest {
	
    @NotEmpty(message = "발주할 상품을 선택해주세요.")
    private List<Long> cartDetailIds;

    private String memo;

    /** 배송 요청 기한 (정하지 않았으면 null) */
    private LocalDate deliveryDueDate;

    @Size(max = 100)
    private String receiverName;
    
    @Size(max = 30)
    private String receiverPhone;

    @Size(max = 255)
    private String destinationAddress;

    /** 겹친다고 안내받고도 그대로 신청하기로 한 발주 번호들. 여기에 없는 발주와 겹치면 접수하지 않는다 (DUPLICATE_ORDER_DRAFT) */
    private List<Long> confirmedOverlapOrderIds;
}
