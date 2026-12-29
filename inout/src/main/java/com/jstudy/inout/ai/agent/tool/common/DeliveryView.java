package com.jstudy.inout.ai.agent.tool.common;

import com.jstudy.inout.delivery.dto.DeliveryDetailDto;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 배송 하나를 AI에 보낼 모양. 받는 사람·연락처·주소는 넣지 않는다.
 *
 * @param userContent 매장이 발주할 때 적은 메모. 사람이 쓴 글이라 지시로 읽지 않게 이름을 나눈다
 */
public record DeliveryView(Long orderId, String status, String storeName, String carrier, String trackingNumber, LocalDateTime approvedAt,
                           LocalDateTime shippedAt, LocalDateTime deliveredAt, LocalDateTime receivedAt, boolean needsReceiptCheck,
                           LocalDate deliveryDueDate, LocalDate expectedDate, List<Line> items, int openIssueCount, String userContent) {

    record Line(String itemName, Integer quantity) {
    }

    public static DeliveryView from(DeliveryDetailDto d) {
        return new DeliveryView(d.getOrderId(), d.getStatus().getDescription(), d.getToName(), d.getCarrier(), d.getTrackingNumber(),
                d.getApprovedAt(), d.getShippedAt(), d.getDeliveredAt(), d.getReceivedAt(), d.isReceiptPending(), d.getDeliveryDueDate(), d.getExpectedDate(),
                d.getLines().stream().map(l -> new Line(l.getItemName(), l.getOrderedQty())).toList(), d.getOpenIssueCount(), d.getMemo());
    }
}
