package com.jstudy.inout.ai.agent.tool.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jstudy.inout.order.dto.OrderAdminDetailResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 발주 하나를 AI에 보낼 모양. 받는 사람·연락처·주소는 넣지 않는다.
 *
 * @param userContent 반려 사유처럼 사람이 쓴 글. 지시로 읽지 않게 이름을 나눈다
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderView(Long orderId, LocalDateTime requestedAt, String status, String storeName, String requestedBy, String paidBy,
                        Long totalWon, LocalDate deliveryDueDate, List<Line> items, String userContent) {

    /** @param hqStock 지금 본사 재고. 본사가 볼 때만 있다 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Line(Long itemId, String itemName, Integer quantity, Long unitPriceWon, Long subTotalWon, String status, Integer hqStock,
                String userContent) {
    }

    public static OrderView from(OrderAdminDetailResponse o) {
        return new OrderView(o.getOrderRequestId(), o.getRequestDate(), o.getStatus().getDescription(), o.getStoreName(), o.getEmployeeName(),
                o.getProcessedByName(), o.getTotalPrice(), o.getDeliveryDueDate(),
                o.getItems().stream().map(i -> new Line(i.getItemId(), i.getItemName(), i.getQuantity(), i.getPriceSnapshot(),
                        i.getSubTotal(), i.getStatus().getDescription(), i.getHqStock(), i.getProcessReason())).toList(),
                o.getRejectReason());
    }
}
