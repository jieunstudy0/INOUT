package com.jstudy.inout.delivery.dto;

import java.time.LocalDate;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Getter;

/**
 * 배송 상세 (본사 배송 관리, 점주·직원 배송 조회): 무엇을 어디로 보내는지, 어떤 발주에서 시작됐는지, 어디까지 진행됐는지.
 */
@Getter
@Builder
public class DeliveryDetailDto {

    // 배송
    private Long deliveryId;
    private DeliveryStatus status;
    private String toName;
    private String receiverName;
    private String receiverPhone;
    private String destinationAddress;
    private String carrier;
    private String trackingNumber;
    private LocalDateTime createdAt;
    private LocalDateTime shippedAt;
    private LocalDateTime deliveredAt;
    /** 본사가 적은 도착 예정일 (없으면 null) */
    private LocalDate expectedDate;
    /** 매장이 수령 확인한 때 */
    private LocalDateTime receivedAt;
    private String receivedByName;
    /** 부족분을 보충 발송했고 매장이 아직 받지 않았으면 그 발송 시각 */
    private LocalDateTime resendShippedAt;
    /** 지금 매장이 수령 확인할 수 있는가 (직원·점주 상세의 [수령 확인] 버튼) */
    private boolean receiptPending;

    // 이 배송이 시작된 발주
    private Long orderId;
    private String requestUserName;
    private LocalDateTime requestDate;
    /** 매장이 적은 배송 요청 기한 (없으면 null) */
    private LocalDate deliveryDueDate;
    /** 발주를 결제한 점주 */
    private String paidByName;
    /** 본사가 승인한 때 (본사에서 누가 승인했는지는 발주에 남지 않는다) */
    private LocalDateTime approvedAt;
    /** 매장이 발주할 때 적은 메모 */
    private String memo;

    /** 이 배송으로 보내는(승인된) 품목 */
    private List<HqReceiptDto.Line> lines;
    /** 보내는 품목의 금액 합계 */
    private long linesTotal;
    /** 같은 발주에 있지만 보내지 않는 품목 (반려·대기) */
    private List<ExcludedLine> excluded;

    private int issueCount;
    private int openIssueCount;

    public record ExcludedLine(String itemName, int quantity, String statusLabel, String reason) {
    }
}
