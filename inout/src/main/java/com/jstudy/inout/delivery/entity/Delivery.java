package com.jstudy.inout.delivery.entity;

import com.jstudy.inout.common.auth.entity.User;
import jakarta.persistence.ManyToOne;
import com.jstudy.inout.common.entity.BaseTimeEntity;
import com.jstudy.inout.order.entity.OrderRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@Table(name = "delivery")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Delivery extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "delivery_id")
    private Long id;

    @Version
    private Long version;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false, unique = true)
    private OrderRequest orderRequest;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DeliveryStatus status;

    @Column(nullable = false, length = 100)
    private String receiverName;

    @Column(nullable = false, length = 30)
    private String receiverPhone;

    @Column(nullable = false, length = 255)
    private String destinationAddress;

    @Column(length = 100, unique = true)
    private String trackingNumber;

    /** 택배사명 (예: CJ대한통운) */
    @Column(length = 50)
    private String carrier;

    private LocalDateTime shippedAt;

    private LocalDateTime deliveredAt;

    /** 본사가 발송할 때 적는 도착 예정일. 예정일을 받기 전에 보낸 배송은 null */
    @Column(name = "expected_date")
    private LocalDate expectedDate;

    /** 매장이 물건을 받고 수령 확인한 시각. 이때 매장 재고가 늘어난다. */
    private LocalDateTime receivedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "received_by")
    private User receivedBy;

    /** 본사가 부족분을 보충 발송한 시각. 매장이 보충분을 수령 확인하면 다시 null이 된다 (null = 보충 중 아님). */
    @Column(name = "resend_shipped_at")
    private LocalDateTime resendShippedAt;

    @Builder
    public Delivery(
            OrderRequest orderRequest,
            DeliveryStatus status,
            String receiverName,
            String receiverPhone,
            String destinationAddress,
            String trackingNumber,
            String carrier,
            LocalDateTime shippedAt,
            LocalDateTime deliveredAt,
            LocalDate expectedDate) {
        this.orderRequest = orderRequest;
        this.status = status != null ? status : DeliveryStatus.READY;
        this.receiverName = receiverName;
        this.receiverPhone = receiverPhone;
        this.destinationAddress = destinationAddress;
        this.trackingNumber = trackingNumber;
        this.carrier = carrier;
        this.shippedAt = shippedAt;
        this.deliveredAt = deliveredAt;
        this.expectedDate = expectedDate;
    }

    /** Mock/연동 운송장 발급 — 택배사·송장번호만 저장 (배송 시작은 별도) */
    public void assignWaybill(String carrier, String trackingNumber) {
        this.carrier = carrier;
        this.trackingNumber = trackingNumber;
    }

    public void startShipping(String trackingNumber, LocalDateTime shippedAt) {
        this.trackingNumber = trackingNumber;
        this.shippedAt = shippedAt;
        this.status = DeliveryStatus.SHIPPING;
    }

    public void startShipping(String carrier, String trackingNumber, LocalDateTime shippedAt) {
        this.carrier = carrier;
        this.trackingNumber = trackingNumber;
        this.shippedAt = shippedAt;
        this.status = DeliveryStatus.SHIPPING;
    }

    /** 예정일을 정할 수 있는 범위: 오늘부터 이 날수 안 */
    public static final int EXPECTED_DATE_MAX_DAYS = 30;

    public void changeExpectedDate(LocalDate expectedDate) {
        this.expectedDate = expectedDate;
    }

    /** 매장 수령 확인. 배송 중이었다면 배송 완료로 함께 바꾼다 (매장이 받았으니 도착한 것이다). */
    public void confirmReceipt(User receiver, LocalDateTime receivedAt) {
        if (this.status == DeliveryStatus.SHIPPING) {
            completeDelivery(receivedAt);
        }
        this.receivedBy = receiver;
        this.receivedAt = receivedAt;
    }

    public boolean isReceived() {
        return receivedAt != null;
    }

    public boolean isResendPending() {
        return resendShippedAt != null;
    }

    /** 본사가 부족분 보충 발송 */
    public void startResend(LocalDateTime shippedAt) {
        this.resendShippedAt = shippedAt;
    }

    /** 매장이 보충분 수령 확인 */
    public void finishResend() {
        this.resendShippedAt = null;
    }

    /** 배송 완료 후 이 기간 안에만 매장 수령 확인을 받는다 (기능 도입 전 오래된 배송 제외) */
    public static final long RECEIPT_WINDOW_DAYS = 14;

    /**
     * 매장이 아직 [수령 확인]할 수 있는 배송인가.
     * 출발했고(배송 중·배송 완료), 아직 받지 않았고, 배송 완료라면 완료 후 14일이 지나지 않았어야 한다.
     * 수령 확인 목록 쿼리(findPendingReceiptsByStore)와 같은 규칙이다.
     */
    public boolean awaitsStoreReceipt(LocalDateTime now) {
        // 이미 받았어도 본사가 보충 발송한 부족분이 있으면 그것을 받아야 한다
        if (isReceived()) return isResendPending();
        if (status == DeliveryStatus.SHIPPING) return true;
        return status == DeliveryStatus.COMPLETED
                && deliveredAt != null
                && !deliveredAt.isBefore(now.minusDays(RECEIPT_WINDOW_DAYS));
    }

    public void completeDelivery(LocalDateTime deliveredAt) {
        this.deliveredAt = deliveredAt;
        this.status = DeliveryStatus.COMPLETED;
    }
}
