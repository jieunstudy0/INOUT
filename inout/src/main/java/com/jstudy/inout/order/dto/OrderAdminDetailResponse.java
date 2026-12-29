package com.jstudy.inout.order.dto;

import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.order.entity.OrderRequest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderStatus;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class OrderAdminDetailResponse {

    private Long orderRequestId;
    private LocalDateTime requestDate;
    private OrderStatus status;
    private String storeName;
    private String employeeName;
    /** 매장 발주는 결제 금액, 본사 입고 요청은 들여오는 값(원가) 합계 (아는 원가가 없으면 null) */
    private Long totalPrice;
    /** 원가를 몰라 합계에서 빠진 품목 수 (본사 입고 요청만) */
    private int unknownCostCount;
    /** 본사 화면이 본 품목·수량. 승인·반려할 때 그대로 돌려보낸다. 본사 상세에서만 채운다 */
    private String quantityKey;
    private String rejectReason;
    /** 배송 요청 기한 (정하지 않았으면 null) */
    private LocalDate deliveryDueDate;
    /** 기안을 확인하고 결제(또는 반려)한 점주. 점주·직원 상세에서만 채운다 */
    private String processedByName;
    /** 점주가 결제하지 않고 반려한 기안인가. false인 반려는 본사가 한 것이다. 점주·직원 상세에서만 채운다 */
    private boolean rejectedByOwner;
    /** 받는 사람·연락처·주소. 점주·직원 상세에서만 채운다 */
    private String receiverName;
    private String receiverPhone;
    private String destinationAddress;
    /** AI 본사 자동발주 여부 */
    private boolean aiSuggestedOrder;
    /** AI 발주 시 가상 공급처 표시명 */
    private String vendorName;
    /** AI 발주 시 예상 입고일시(승인일 + 3일) */
    private LocalDateTime expectedInboundAt;
    /** 화면 뱃지용 입고 상태 라벨 */
    private String inboundStatusLabel;
    /** 자체 공장 생산 요청인가 (대금 없음, 입고 때 로트 번호) */
    private boolean production;
    /** 생산 단계 (생산 요청만): WAITING → IN_PROGRESS → SHIPPED */
    private com.jstudy.inout.order.entity.ProductionStage productionStage;
    private LocalDateTime productionStartedAt;
    private LocalDateTime productionShippedAt;
    /** 직접 작성한 입고 요청의 구분 글자 (예: 신상품 첫 입고). 없으면 null */
    private String inboundPurposeLabel;
    /** 희망 입고일 (정했을 때만) */
    private java.time.LocalDate desiredInboundDate;
    /** 나눠 받기 허용 (본사 구매만. 정하지 않은 요청은 true) */
    private Boolean allowPartialInbound;
    private List<ItemDto> items;

    /** 점주·직원이 보는 발주 상세. 본사 재고와 본사 입고 정보는 넣지 않는다 */
    public static OrderAdminDetailResponse forStore(OrderRequest order, boolean rejectedByOwner) {
        return OrderAdminDetailResponse.builder()
                .orderRequestId(order.getId())
                .requestDate(order.getRequestDate())
                .status(order.getStatus())
                .storeName(UserDisplayNames.storeName(order.getRequestUser()))
                .employeeName(UserDisplayNames.displayName(order.getRequestUser()))
                .totalPrice(order.getTotalPrice())
                .rejectReason(order.getRejectReason())
                .deliveryDueDate(order.getDeliveryDueDate())
                .processedByName(order.getProcessUser() == null ? null : UserDisplayNames.displayName(order.getProcessUser()))
                .rejectedByOwner(rejectedByOwner)
                .receiverName(order.getReceiverName())
                .receiverPhone(order.getReceiverPhone())
                .destinationAddress(order.getDestinationAddress())
                .items(order.getOrderDetails().stream().map(d -> ItemDto.builder()
                        .orderDetailId(d.getOrderDetailId())
                        .itemId(d.getItem().getItemId())
                        .itemName(d.getItem().getName())
                        .imageUrl(d.getItem().getImageUrl())
                        .quantity(d.getRequestQuantity())
                        .priceSnapshot(d.getItemPriceSnapshot())
                        .subTotal(d.getItemPriceSnapshot() != null ? d.getItemPriceSnapshot() * d.getRequestQuantity() : 0L)
                        .status(d.getStatus())
                        .processReason(d.getProcessReason())
                        .build()).toList())
                .build();
    }

    @Getter
    @Builder
    public static class ItemDto {
        private Long orderDetailId;
        private Long itemId;
        private String itemName;
        private String imageUrl;
        private Integer quantity;
        private Long priceSnapshot;
        private Long subTotal;
        private OrderDetailStatus status;
        /** 반려하거나 대기로 둔 사유 (없으면 null) */
        private String processReason;
        @JsonProperty("isAiSuggested")
        private boolean isAiSuggested;
        private String aiReason;
        /** 실제로 받은 수량 (입고·수령 확인 전이면 null) */
        private Integer receivedQuantity;
        /** 지금 본사 재고 (본사 상세에서만 채운다). 승인 전에 부족한지 미리 보여 주는 용도 */
        private Integer hqStock;
        /** 품목별 요청 사항 (입고 요청 직접 작성) */
        private String lineNote;
        /** 공장 출고 때 적은 로트 번호·유통기한 (생산 요청만) */
        private String lotNo;
        private java.time.LocalDate expiryDate;
    }
}
