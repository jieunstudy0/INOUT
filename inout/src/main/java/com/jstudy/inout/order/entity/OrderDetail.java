package com.jstudy.inout.order.entity;

import java.time.LocalDateTime;
import com.jstudy.inout.stock.entity.Item;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.AccessLevel;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
@Table(name = "order_detail")
public class OrderDetail {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "order_detail_id")
    private Long orderDetailId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "item_id", nullable = false)
    private Item item;

    @Column(name = "request_quantity", nullable = false)
    private Integer requestQuantity; 

    @Column(name = "item_price_snapshot", nullable = false)
    private Long itemPriceSnapshot;

    /**
     * 한 개당 원가. 나중에 원가가 바뀌어도 지난 기록이 달라지지 않게 그때 값을 남긴다. 원가를 몰랐으면 null (0원이 아니다).
     * 매장 발주: 본사 재고에서 빠질 때의 평균 원가. 본사 입고 요청: 요청할 때 그 공급처의 매입가·생산 원가
     */
    @Column(name = "unit_cost")
    private Long unitCost;

    /** 본사가 승인해 재고에서 뺀 때 (매장 발주만). 칼럼이 생기기 전에 승인한 품목은 null이고 발주의 처리 시각으로 본다 */
    @Column(name = "shipped_at")
    private LocalDateTime shippedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
    
    @Enumerated(EnumType.STRING) 
    @Column(nullable = false)
    @Builder.Default
    private OrderDetailStatus status = OrderDetailStatus.WAITING; 

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id")
    private OrderRequest orderRequest;

    @Column(nullable = false)
    @Builder.Default
    private boolean isAiSuggested = false;

    @Column(length = 500)
    private String aiReason;

    /** 매장이 수령 확인한 수량. 수령 전이면 null. 발주 수량보다 적으면 그만큼 덜 받은 것이다. */
    @Column(name = "received_quantity")
    private Integer receivedQuantity;

    /** 본사가 부족분을 보충 발송했고 매장이 아직 받지 않은 수량. 없으면 null 또는 0. */
    @Column(name = "resend_pending_quantity")
    private Integer resendPendingQuantity;

    /** 지금까지 보충 발송한 수량 합계 (여러 번 보낼 수 있다) */
    @Column(name = "resent_quantity")
    private Integer resentQuantity;

    /** 배송 이상으로 예치금에 환불한 수량 합계. 더 보낼 것이 아니므로 부족에서 뺀다 (없으면 null) */
    @Column(name = "refunded_quantity")
    private Integer refundedQuantity;

    /** 도착했지만 파손되어 못 쓴다고 본사가 확인한 수량 합계 (없으면 null). 받은 수량에는 들어가지 않는다 */
    @Column(name = "damaged_quantity")
    private Integer damagedQuantity;

    /** 덜 온 물건이 본사 창고에 남아 있어 본사 재고로 되돌린 수량 합계 (없으면 null) */
    @Column(name = "returned_quantity")
    private Integer returnedQuantity;

    /** 품목별 요청 사항 (입고 요청 직접 작성에서만. 예: 유통기한 6개월 이상). 입고 검수 때 보여 준다 */
    @Column(name = "line_note", length = 100)
    private String lineNote;

    /** 공장이 출고할 때 적은 로트 번호 (자체 공장 생산 요청만). 입고 검수 창에 채워 준다 */
    @Column(name = "lot_no", length = 40)
    private String lotNo;

    /** 공장이 출고할 때 적은 유통기한 (선택) */
    @Column(name = "expiry_date")
    private java.time.LocalDate expiryDate;

    /** 본사가 이 품목을 반려하거나 대기로 둔 사유. 승인했거나 아직 처리하지 않았으면 null */
    @Column(name = "process_reason", length = 200)
    private String processReason;

    public void recordLot(String lotNo, java.time.LocalDate expiryDate) {
        this.lotNo = lotNo;
        this.expiryDate = expiryDate;
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
    }

    public void updateStatus(OrderDetailStatus newStatus) {
        this.status = newStatus;
    }

    /** 매장 발주: 승인해 본사 재고에서 뺐다. 그때의 원가를 남긴다 (모르면 null) */
    public void recordShipment(Long unitCost, LocalDateTime at) {
        this.unitCost = unitCost;
        this.shippedAt = at;
    }

    /** 본사 입고 요청: 요청할 때 원가를 몰랐으면 받을 때의 값으로 채운다. 이미 있으면 그대로 둔다 */
    public void fillUnitCost(Long unitCost) {
        if (this.unitCost == null) {
            this.unitCost = unitCost;
        }
    }

    /** 본사가 품목 하나를 정한다. 승인하면 앞서 대기로 두며 남긴 사유는 지운다 */
    public void decide(OrderDetailStatus newStatus, String reason) {
        this.status = newStatus;
        this.processReason = newStatus == OrderDetailStatus.APPROVED ? null : reason;
    }

    public void recordReceived(int quantity) {
        this.receivedQuantity = quantity;
    }

    /** 본사 구매: 지금까지 창고에 받은 수량 (아직 안 받았으면 0) */
    public int inboundReceived() {
        return receivedQuantity == null ? 0 : receivedQuantity;
    }

    /** 본사 구매: 아직 들어오지 않은 수량 = 발주 수량 - 지금까지 받은 수량 */
    public int inboundRemaining() {
        return Math.max(0, requestQuantity - inboundReceived());
    }

    /** 본사 구매: 이번에 받은 만큼 더한다 (여러 번 나눠 받을 수 있다). 검사(0 ≤ 수량 ≤ 남은 수량)는 서비스가 먼저 한다. */
    public void addInbound(int quantity) {
        this.receivedQuantity = inboundReceived() + quantity;
    }

    /** 보충 발송 중인 수량 (없으면 0) */
    public int resendPending() {
        return resendPendingQuantity == null ? 0 : resendPendingQuantity;
    }

    /**
     * 아직 채워지지 않은 부족 수량 = 발주 수량 - 받은 수량 - 보충 발송 중인 수량 - 환불한 수량.
     * 수령 확인 전이면 0 (부족을 아직 모른다).
     */
    public int remainingShortage() {
        if (receivedQuantity == null) {
            return 0;
        }
        return Math.max(0, requestQuantity - receivedQuantity - resendPending() - refunded());
    }

    public int refunded() {
        return refundedQuantity == null ? 0 : refundedQuantity;
    }

    public int damaged() {
        return damagedQuantity == null ? 0 : damagedQuantity;
    }

    /**
     * 본사가 보냈는데 어디 있는지 정해지지 않은 수량 = 보낸 수량 - 받은 수량 - 파손 확인 - 본사 재고로 되돌린 수량.
     * 신고가 여러 건이어도 같은 물건을 두 번 되돌리거나 두 번 파손으로 세지 않게, 확인 수량은 이 값을 넘지 못한다.
     */
    public int unaccounted() {
        if (receivedQuantity == null) {
            return 0;
        }
        int sent = requestQuantity + (resentQuantity == null ? 0 : resentQuantity) - resendPending();
        return Math.max(0, sent - receivedQuantity - damaged() - (returnedQuantity == null ? 0 : returnedQuantity));
    }

    // 아래 넷은 배송 이상 처리(DeliveryIssueService)에서 쓴다. 검사는 서비스가 먼저 한다.

    /** 받았다고 적었지만 실제로는 못 받았거나 못 쓰는 수량을 받은 수량에서 뺀다 */
    public void takeBackReceived(int quantity) {
        this.receivedQuantity -= quantity;
    }

    public void addDamaged(int quantity) {
        this.damagedQuantity = damaged() + quantity;
    }

    public void addReturnedToHq(int quantity) {
        this.returnedQuantity = (returnedQuantity == null ? 0 : returnedQuantity) + quantity;
    }

    public void addRefunded(int quantity) {
        this.refundedQuantity = refunded() + quantity;
    }

    /** 본사가 부족분을 보충 발송한다. 검사(0 < 수량 ≤ 남은 부족)는 서비스가 먼저 한다. */
    public void startResend(int quantity) {
        this.resendPendingQuantity = resendPending() + quantity;
        this.resentQuantity = (resentQuantity == null ? 0 : resentQuantity) + quantity;
    }

    /** 매장이 보충분을 받았다. 받은 만큼 받은 수량에 더하고, 보충 중 수량은 비운다 (덜 왔으면 그만큼 다시 부족으로 남는다). */
    public void receiveResend(int quantity) {
        this.receivedQuantity = (receivedQuantity == null ? 0 : receivedQuantity) + quantity;
        this.resendPendingQuantity = 0;
    }

    public void updateQuantity(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("수량은 1 이상이어야 합니다.");
        }
        this.requestQuantity = quantity;
    }
}
