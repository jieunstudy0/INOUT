package com.jstudy.inout.delivery.dto;

import java.time.LocalDate;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

public class DeliveryDto {

    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CreateRequest {
        @NotBlank
        @Size(max = 100)
        private String receiverName;

        @NotBlank
        @Size(max = 30)
        private String receiverPhone;

        @NotBlank
        @Size(max = 255)
        private String destinationAddress;
    }

    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class StartShippingRequest {
        @NotBlank
        @Size(max = 100)
        private String trackingNumber;

        private LocalDateTime shippedAt;

        /** 도착 예정일 (발송일부터 30일 안) */
        private LocalDate expectedDate;
    }

    public record ExpectedDateRequest(@NotNull(message = "도착 예정일을 골라 주세요.") LocalDate expectedDate) {
    }

    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CompleteDeliveryRequest {
        private LocalDateTime deliveredAt;
    }

    @Getter
    @Builder
    public static class DetailResponse {
        private Long deliveryId;
        private Long orderId;
        private DeliveryStatus status;
        private String receiverName;
        private String receiverPhone;
        private String destinationAddress;
        private String trackingNumber;
        private String carrier;
        private LocalDateTime shippedAt;
        private LocalDateTime deliveredAt;
        private LocalDate expectedDate;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Getter
    @Builder(toBuilder = true)
    public static class ListItem {
        private Long deliveryId;
        private Long orderId;
        private String receiverName;
        private DeliveryStatus status;
        private String trackingNumber;
        private String carrier;
        private LocalDateTime createdAt;
        private LocalDateTime shippedAt;
        private LocalDateTime deliveredAt;
        /** 본사가 적은 도착 예정일 (없으면 null) */
        private LocalDate expectedDate;
        /** 매장이 적은 배송 요청 기한 (없으면 null) */
        private LocalDate deliveryDueDate;
        /** 매장이 수령 확인한 시각 (아직이면 null) */
        private LocalDateTime receivedAt;
        /** 지금 매장이 [수령 확인]할 수 있는 배송인지 (직원 배송 조회의 [수령 확인하기] 버튼) */
        private boolean receiptPending;
        /** 이 발주에 들어온 배송 이상 신고 수 (본사 목록에서만 채움, 그 밖에는 null) */
        private Integer issueCount;
        /** 그중 아직 처리 안 된(접수·처리 중) 신고 수 */
        private Integer openIssueCount;
        /** 받는 매장 (본사 목록에서만 채움) */
        private String toName;
        /** 보내는 첫 품목과 품목 수 */
        private String firstItemName;
        private Integer itemCount;
    }

    public static DetailResponse from(Delivery delivery) {
        return DetailResponse.builder()
                .deliveryId(delivery.getId())
                .orderId(delivery.getOrderRequest().getId())
                .status(delivery.getStatus())
                .receiverName(delivery.getReceiverName())
                .receiverPhone(delivery.getReceiverPhone())
                .destinationAddress(delivery.getDestinationAddress())
                .trackingNumber(delivery.getTrackingNumber())
                .carrier(delivery.getCarrier())
                .shippedAt(delivery.getShippedAt())
                .deliveredAt(delivery.getDeliveredAt())
                .expectedDate(delivery.getExpectedDate())
                .createdAt(delivery.getCreatedAt())
                .updatedAt(delivery.getUpdatedAt())
                .build();
    }

    /** 본사 목록용. 받는 매장을 읽으므로 발주한 사람·매장을 함께 가져온 배송에만 쓴다 (아니면 N+1) */
    public static ListItem toHqListItem(Delivery delivery) {
        return toListItem(delivery).toBuilder()
                .toName(UserDisplayNames.storeName(delivery.getOrderRequest().getRequestUser())).build();
    }

    public static ListItem toListItem(Delivery delivery) {
        return ListItem.builder()
                .deliveryId(delivery.getId())
                .orderId(delivery.getOrderRequest().getId())
                .receiverName(delivery.getReceiverName())
                .status(delivery.getStatus())
                .trackingNumber(delivery.getTrackingNumber())
                .carrier(delivery.getCarrier())
                .createdAt(delivery.getCreatedAt())
                .shippedAt(delivery.getShippedAt())
                .deliveredAt(delivery.getDeliveredAt())
                .expectedDate(delivery.getExpectedDate())
                .deliveryDueDate(delivery.getOrderRequest().getDeliveryDueDate())
                .receivedAt(delivery.getReceivedAt())
                .receiptPending(delivery.awaitsStoreReceipt(LocalDateTime.now()))
                .build();
    }
}
