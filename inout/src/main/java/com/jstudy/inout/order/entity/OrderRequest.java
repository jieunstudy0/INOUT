package com.jstudy.inout.order.entity;

import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.exception.ErrorCode;
import java.util.stream.Collectors;
import java.util.Comparator;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.ArrayList;
import com.jstudy.inout.common.auth.entity.User;
import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "order_request") 
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class OrderRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "order_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_user_id", nullable = false)
    private User requestUser; 

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "process_user_id")
    private User processUser;

    @Enumerated(EnumType.STRING)
    @Column(length = 30, nullable = false)
    private OrderStatus status;

    /**
     * 발주 종류. MySQL ENUM이 아니라 VARCHAR로 둔다 (값을 늘려도 기존 DB가 깨지지 않게 — ChangeRequestColumnRunner와 같은 이유).
     * 예전 행은 비어 있을 수 있어 칼럼은 null을 허용하고, 시작할 때 OrderTypeColumnRunner가 채운다. 읽을 때는 getOrderType()이 null을 매장 발주로 본다.
     */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "order_type", length = 20)
    @Builder.Default
    private OrderType orderType = OrderType.STORE_ORDER;

    private Long totalPrice;
    
    private LocalDateTime requestDate;
    
    private LocalDateTime processDate; 
    
    private String rejectReason;

    @Column(length = 255)
    private String memo;

    @Column(length = 100)
    private String receiverName;

    @Column(length = 30)
    private String receiverPhone;

    @Column(length = 255)
    private String destinationAddress;

    /** 배송 요청 기한: 매장이 이 날까지 꼭 받아야 한다고 적은 날 (매장 발주만, 선택). 본사가 참고하는 요청이지 보장된 날짜가 아니다 */
    @Column(name = "delivery_due_date")
    private LocalDate deliveryDueDate;

    /** 본사 구매 발주의 협력사 (매장 발주는 null) */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendor_id")
    private com.jstudy.inout.stock.entity.Vendor vendor;

    /** 본사 입고 요청의 구분 (직접 작성한 요청만. AI 초안·매장 발주는 null). MySQL ENUM이 아니라 VARCHAR */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "inbound_purpose", length = 20)
    private InboundPurpose inboundPurpose;

    /** 희망 입고일 (직접 작성한 요청만). 협력사 입고 기간보다 이르게는 정할 수 없다 */
    @Column(name = "desired_inbound_date")
    private java.time.LocalDate desiredInboundDate;

    /** 나눠 받기 허용. false면 덜 왔을 때 기다리지 않고 받은 만큼만 입고하고 닫는다. null(예전 요청·AI 초안)은 허용 */
    @Column(name = "allow_partial_inbound")
    private Boolean allowPartialInbound;

    /** 협력사의 답 (협력사 입고 요청만). 답을 받는 단계가 생기기 전의 요청은 null이고, 이미 배송이 시작됐으므로 수락한 것으로 본다 */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "supplier_reply", length = 20)
    private SupplierReply supplierReply;

    @Column(name = "supplier_replied_at")
    private LocalDateTime supplierRepliedAt;

    /** 생산 단계 (자체 공장 생산 요청만). 읽을 때는 getProductionStage() */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "production_stage", length = 20)
    private ProductionStage productionStage;

    @Column(name = "production_started_at")
    private LocalDateTime productionStartedAt;

    /** 공장이 본사 창고로 보낸 때 */
    @Column(name = "production_shipped_at")
    private LocalDateTime productionShippedAt;

    @OneToMany(mappedBy = "orderRequest", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default 
    private List<OrderDetail> orderDetails = new ArrayList<>();

    public OrderType getOrderType() {
        return orderType == null ? OrderType.STORE_ORDER : orderType;
    }

    /** 본사가 협력사에 내는 구매 발주인가 — 이 판별은 여기 한 곳에서만 한다 */
    public boolean isHqPurchase() {
        return getOrderType() == OrderType.HQ_PURCHASE;
    }

    /** 본사 구매 발주 물건이 들어오는 곳 */
    public static final String HQ_INBOUND_ADDRESS = "본사 중앙창고";

    /** 본사 구매 발주의 협력사 이름 (협력사가 없으면 기본 협력사) */
    public String vendorName() {
        return com.jstudy.inout.stock.entity.Vendor.nameOf(vendor);
    }

    /** 입고 예정일 = 승인일(없으면 요청일) + 협력사 리드타임. 예전에는 협력사와 상관없이 +3일 고정이었다 */
    public LocalDateTime expectedInboundAt() {
        if (desiredInboundDate != null) {
            return desiredInboundDate.atStartOfDay();   // 희망 입고일을 정했으면 그날 (만들 때 입고 기간보다 이른 날은 거절한다)
        }
        LocalDateTime base = processDate != null ? processDate
                : (requestDate != null ? requestDate : LocalDateTime.now());
        return base.plusDays(com.jstudy.inout.stock.entity.Vendor.leadTimeOf(vendor));
    }

    /**
     * 본사 구매 발주를 승인할 때 배송 정보(보내는 협력사 → 본사 창고)를 채운다.
     * 초안은 받는 사람 칸이 "(AI 초안)"·"미정"이라 승인 시점에 협력사 이름·연락처와 창고 주소로 바꾼다.
     * (예전에는 OrderAdmService·OrderApprovalTxService에 같은 코드가 두 벌 있었다)
     */
    public void prepareHqPurchaseSnapshot() {
        boolean missing = receiverName == null || receiverName.isBlank()
                || receiverPhone == null || receiverPhone.isBlank()
                || destinationAddress == null || destinationAddress.isBlank()
                || "미정".equals(receiverName) || "(AI 초안)".equals(receiverName)
                || "미정".equals(receiverPhone)
                || destinationAddress.startsWith("미정");
        if (missing) {
            updateReceiverSnapshot(vendorName(), com.jstudy.inout.stock.entity.Vendor.phoneOf(vendor), HQ_INBOUND_ADDRESS);
        }
        if (!isProduction() && supplierReply == null) {
            this.supplierReply = SupplierReply.WAITING;   // 협력사에 보냈다. 받아들여야 배송이 시작된다
        }
        if (memo == null || !memo.contains("공급처:")) {
            String tag = "[공급처:" + vendorName() + "]";
            String next = (memo == null ? "" : memo + " ") + tag;
            this.memo = next.length() > 255 ? next.substring(0, 255) : next;
        }
    }

    /** 본사 입고 요청에서 실제로 보낸 품목. 반려한 품목은 빼고, 모두 반려해 닫힌 요청은 원래 품목을 돌려준다 */
    public List<OrderDetail> purchaseLines() {
        List<OrderDetail> live = orderDetails.stream().filter(d -> d.getStatus() != OrderDetailStatus.REJECTED).toList();
        return live.isEmpty() ? orderDetails : live;
    }

    /**
     * 본사 입고 요청의 금액 = 원가를 아는 품목의 (원가 × 요청 수량) 합계. 아는 품목이 하나도 없으면 null.
     * totalPrice는 매장에 파는 값으로 계산한 것이라 사 오는 금액이 아니다.
     */
    public Long purchaseCost() {
        List<OrderDetail> known = purchaseLines().stream().filter(d -> d.getUnitCost() != null).toList();
        return known.isEmpty() ? null : known.stream().mapToLong(d -> d.getUnitCost() * d.getRequestQuantity()).sum();
    }

    /** 원가를 몰라 {@link #purchaseCost()}에서 빠진 품목 수 */
    public int unknownCostLines() {
        return (int) purchaseLines().stream().filter(d -> d.getUnitCost() == null).count();
    }

    /** 자체 공장에 낸 생산 요청인가 (본사 구매 발주 중 입고처가 공장인 것). 대금이 없고, 입고 때 로트 번호를 적는다 */
    public boolean isProduction() {
        return isHqPurchase() && com.jstudy.inout.stock.entity.Vendor.isFactory(vendor);
    }

    /**
     * 생산 단계. 생산 요청이 아니면 null.
     * 단계가 생기기 전에 만든 생산 요청(칼럼이 빈 행)은 만들 때 이미 배송이 시작됐으므로 출고한 것으로 본다.
     */
    public ProductionStage getProductionStage() {
        if (!isProduction()) {
            return null;
        }
        return productionStage == null ? ProductionStage.SHIPPED : productionStage;
    }

    /** 공장이 만들기 시작했다 (생산 대기 → 생산 중) */
    public void startProduction(LocalDateTime at) {
        requireStage(ProductionStage.WAITING, "생산 대기 상태의 생산 요청만 생산을 시작할 수 있습니다.");
        this.productionStage = ProductionStage.IN_PROGRESS;
        this.productionStartedAt = at;
    }

    /** 공장이 다 만들어 보냈다 (생산 중 → 공장 출고) */
    public void shipFromFactory(LocalDateTime at) {
        requireStage(ProductionStage.IN_PROGRESS, "생산 중인 생산 요청만 출고할 수 있습니다.");
        this.productionStage = ProductionStage.SHIPPED;
        this.productionShippedAt = at;
    }

    /** 공장이 만들 수 없다고 했다 (생산 대기·생산 중 → 취소). 이미 출고한 것은 되돌릴 수 없다 */
    public void cancelProduction(String reason, LocalDateTime at) {
        if (!isProductionOpen() || getProductionStage() == ProductionStage.SHIPPED) {
            throw stageError("생산 대기나 생산 중인 생산 요청만 생산 불가로 닫을 수 있습니다.");
        }
        this.status = OrderStatus.CANCELLED;
        this.rejectReason = reason;
        this.processDate = at;
    }

    /** 품목 결정이 끝나 공장이 진행하는 생산 요청인가 (AI 제안 중이거나 닫힌 것은 아님) */
    public boolean isProductionOpen() {
        return isProduction() && isSent();
    }

    /** 품목 결정이 끝나 공장·협력사에 보낸 요청인가 (초안·품목 고르는 중·닫힌 것은 아님) */
    private boolean isSent() {
        return (status == OrderStatus.APPROVED || status == OrderStatus.PARTIAL)
                && orderDetails.stream().noneMatch(d -> d.getStatus().isWaiting());
    }

    /** 일부 품목만 승인했고 나머지도 모두 정해졌는가 (대기·처리 전 품목이 남아 있으면 아니다) */
    public boolean isPartialDecided() {
        return status == OrderStatus.PARTIAL
                && orderDetails.stream().noneMatch(d -> d.getStatus().canUpdate())
                && orderDetails.stream().anyMatch(d -> d.getStatus() == OrderDetailStatus.APPROVED);
    }

    /** 협력사에 보내고 답을 기다리는 중인가 */
    public boolean isAwaitingSupplier() {
        return isHqPurchase() && !isProduction() && isSent() && supplierReply == SupplierReply.WAITING;
    }

    /** 공장·협력사가 물건을 보낼 준비가 됐는가 — 이때만 본사 창고로 오는 배송을 시작한다 */
    public boolean isReadyToShipToHq() {
        return isProduction() ? getProductionStage() == ProductionStage.SHIPPED : supplierReply != SupplierReply.WAITING;
    }

    /** 협력사가 받아들였다 */
    public void acceptBySupplier(LocalDateTime at) {
        requireAwaitingSupplier("협력사 수락을 기다리는 입고 요청만 수락으로 바꿀 수 있습니다.");
        this.supplierReply = SupplierReply.ACCEPTED;
        this.supplierRepliedAt = at;
    }

    /** 협력사가 거절했거나, 받아들이기 전에 본사가 거둬들였다. 이미 수락한 요청은 닫을 수 없다 */
    public void declineBySupplier(String reason, LocalDateTime at) {
        requireAwaitingSupplier("협력사가 아직 수락하지 않은 입고 요청만 거절로 닫을 수 있습니다.");
        this.status = OrderStatus.CANCELLED;
        this.supplierRepliedAt = at;
        this.rejectReason = reason;
        this.processDate = at;
    }

    private void requireAwaitingSupplier(String message) {
        if (!isAwaitingSupplier()) {
            throw stageError(message);
        }
    }

    /** 입고 요청의 단계 (본사 구매 발주만). 화면의 탭·상태는 모두 이 값으로 나눈다 */
    public InboundStage inboundStage() {
        return switch (status) {
            case COMPLETED -> InboundStage.COMPLETED;
            case REJECTED, CANCELLED -> InboundStage.CLOSED;
            case APPROVED, PARTIAL -> !isSent() ? InboundStage.DRAFT
                    : isAwaitingSupplier() || getProductionStage() == ProductionStage.WAITING ? InboundStage.REQUESTED
                    : InboundStage.ACCEPTED;
            default -> InboundStage.DRAFT;
        };
    }

    private void requireStage(ProductionStage expected, String message) {
        if (!isProductionOpen() || getProductionStage() != expected) {
            throw stageError(message);
        }
    }

    private static com.jstudy.inout.common.exception.InoutException stageError(String message) {
        return new com.jstudy.inout.common.exception.InoutException(
                com.jstudy.inout.common.exception.ErrorCode.INVALID_ORDER_STATUS, message + " 새로고침 후 다시 확인해 주세요.");
    }

    /** 나눠 받기를 허용하는가 (정하지 않은 요청은 허용) */
    public boolean allowsPartialInbound() {
        return !Boolean.FALSE.equals(allowPartialInbound);
    }

    private static final int DUE_DATE_MAX_DAYS = 90;

    /** 배송 요청 기한은 내일부터 90일 안이어야 한다. 정하지 않으면(null) 그대로 둔다 */
    public static LocalDate checkDueDate(LocalDate dueDate, LocalDate today) {
        if (dueDate != null && (!dueDate.isAfter(today) || dueDate.isAfter(today.plusDays(DUE_DATE_MAX_DAYS)))) {
            throw new com.jstudy.inout.common.exception.InoutException(com.jstudy.inout.common.exception.ErrorCode.INVALID_DUE_DATE);
        }
        return dueDate;
    }

    public void updateDeliveryDueDate(LocalDate dueDate) {
        this.deliveryDueDate = dueDate;
    }

    /**
     * 품목과 수량을 한 줄로 적은 값 (예: "11:3,12:5"). 본사 화면이 받아 뒀다가 승인·반려할 때 돌려보낸다.
     * 합계 금액만 비교하면 한 품목을 줄이고 다른 품목을 늘려 금액이 같아진 경우를 놓친다.
     */
    public String quantityKey() {
        return orderDetails.stream()
                .sorted(Comparator.comparing(OrderDetail::getOrderDetailId))
                .map(d -> d.getOrderDetailId() + ":" + d.getRequestQuantity())
                .collect(Collectors.joining(","));
    }

    /** 본사가 보고 정한 수량이 지금 수량과 같은지. 발주를 잠근 뒤에 부른다. 본사가 낸 입고 요청은 점주가 바꿀 수 없어 보지 않는다 */
    public void requireSameQuantities(String seenKey) {
        if (!isHqPurchase() && !quantityKey().equals(seenKey)) {
            throw new InoutException(ErrorCode.ORDER_CHANGED);
        }
    }

    public void updateStatus(OrderStatus newStatus) {
        this.status = newStatus;
    }

    public void updateProcessDate(LocalDateTime date) {
        this.processDate = date;
    }
      
    public void updateRejectReason(String rejectReason) {
        this.rejectReason = rejectReason;
    }

    public void updateMemo(String memo) {
        this.memo = memo;
    }

    /** 발주 승인/물류 처리 전 스냅샷(공급처/연락처/주소) 정보를 갱신한다. */
    public void updateReceiverSnapshot(String receiverName, String receiverPhone, String destinationAddress) {
        this.receiverName = receiverName;
        this.receiverPhone = receiverPhone;
        this.destinationAddress = destinationAddress;
    }

    public void updateTotalPrice(Long totalPrice) {
        this.totalPrice = totalPrice;
    }

    public void assignProcessUser(User processUser) {
        this.processUser = processUser;
    }
    
}