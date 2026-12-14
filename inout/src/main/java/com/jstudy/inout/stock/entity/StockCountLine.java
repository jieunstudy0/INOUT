package com.jstudy.inout.stock.entity;

import java.time.LocalDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;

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
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 실사표의 한 줄 = 매장 재고 한 행. 출력 시점의 상품 정보와 매장 재고 수량을 그대로 복사해 둔다(스냅샷).
 * 출력 후 상품 이름·위치·재고가 바뀌어도 영수증에 찍힌 내용과 같아야 사진과 맞춰 볼 수 있기 때문이다.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "stock_count_line",
        uniqueConstraints = @UniqueConstraint(columnNames = {"sheet_id", "line_no"}))
public class StockCountLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "line_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sheet_id", nullable = false)
    private StockCountSheet sheet;

    /** 영수증 맨 앞에 찍히는 번호(1부터). AI가 사진의 줄과 상품을 맞추는 기준이다. */
    @Column(name = "line_no", nullable = false)
    private Integer lineNo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_stock_id", nullable = false)
    private StoreStock storeStock;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "item_name", nullable = false, length = 100)
    private String itemName;

    @Column(length = 20)
    private String location;

    @Column(name = "unit_description", length = 100)
    private String unitDescription;

    /** 출력 시점의 매장 재고. 반영할 차이는 (실재고 - 이 값)으로 계산한다. */
    @Column(name = "system_qty", nullable = false)
    private Integer systemQty;

    /**
     * systemQty를 읽을 때 이 매장 재고에 있던 마지막 실사 이력 번호(없으면 0). 이보다 뒤의 실사 이력만 "만든 뒤 다른 실사로 고친 수량"이다.
     * 시각으로 비교하면, 시각이 같게 찍히거나 다른 승인이 끝나기 직전에 만든 실사표에서 그 승인분을 놓친다.
     * 이 칼럼이 생기기 전 실사표는 null이고, 예전처럼 만든 시각으로 비교한다.
     */
    @Column(name = "last_count_history_id")
    private Long lastCountHistoryId;

    @Column(name = "min_stock_level", nullable = false)
    private Integer minStockLevel;

    /** MySQL ENUM이면 새 이유를 저장하지 못해 VARCHAR로 둔다 (StockCountColumnRunner가 예전 칼럼을 넓힌다) */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private StockCountReason reason;

    /** AI가 사진에서 읽은 수량. 읽지 못했으면 null. 참고용이며 그대로 반영하지 않는다. */
    @Column(name = "ai_counted_qty")
    private Integer aiCountedQty;

    /** AI가 글씨를 확실히 읽었는지. false면 화면에서 강조해 사람이 다시 보게 한다. */
    @Column(name = "ai_confident")
    private Boolean aiConfident;

    /** 직원이 확인·제출한 실재고. null이면 이번에 세지 않은 상품으로 보고 반영하지 않는다. */
    @Column(name = "counted_qty")
    private Integer countedQty;

    /** 승인 시 실제로 더하거나 뺀 수량. 반영 전이면 null, 차이가 없었으면 0. */
    @Column(name = "applied_diff")
    private Integer appliedDiff;

    /**
     * 점주가 영수증(AI가 읽은 값)을 보고 실재고를 정정했다면, 정정 전 직원이 제출한 값. 정정하지 않았으면 null.
     * 누가·언제 바꿨는지와 함께 남겨, 제출값과 정정값을 모두 확인할 수 있게 한다.
     */
    @Column(name = "corrected_from_qty")
    private Integer correctedFromQty;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "corrected_by")
    private User correctedBy;

    private LocalDateTime correctedAt;

    @Builder
    private StockCountLine(Integer lineNo, StoreStock storeStock, StockCountReason reason, Long lastCountHistoryId) {
        Item item = storeStock.getItem();
        this.lineNo = lineNo;
        this.storeStock = storeStock;
        this.itemId = item.getItemId();
        this.itemName = item.getName();
        this.location = storeStock.getLocation();
        this.unitDescription = item.getUnitDescription();
        this.systemQty = storeStock.getQuantity();
        this.lastCountHistoryId = lastCountHistoryId;
        this.minStockLevel = storeStock.getMinStockLevel();
        this.reason = reason;
    }

    void attachTo(StockCountSheet sheet) {
        this.sheet = sheet;
    }

    void recordAiReading(Integer qty, Boolean confident) {
        this.aiCountedQty = qty;
        this.aiConfident = confident;
    }

    void submitCount(Integer qty) {
        this.countedQty = qty;
        // 반려 뒤 다시 제출하면 예전 정정 기록은 새 제출값과 맞지 않으므로 지운다
        this.correctedFromQty = null;
        this.correctedBy = null;
        this.correctedAt = null;
    }

    /**
     * 영수증 값으로 정정할 수 있는지 검사하고, 바뀔 양(영수증 값 - 제출값)을 돌려준다. 아무것도 바꾸지 않는다.
     * AI가 확실히 읽은 값이 있고, 직원이 낸 값과 다르며, 아직 정정하지 않은 줄만 된다.
     */
    public int receiptCorrectionDelta() {
        if (correctedFromQty != null) {
            throw new InoutException(ErrorCode.STOCK_COUNT_RECEIPT_NOT_APPLICABLE, "이미 영수증 값으로 정정한 품목입니다.");
        }
        if (aiCountedQty == null || !Boolean.TRUE.equals(aiConfident)) {
            throw new InoutException(ErrorCode.STOCK_COUNT_RECEIPT_NOT_APPLICABLE,
                    "AI가 영수증 숫자를 확실히 읽지 못한 품목은 바꿀 수 없습니다. 반려해 다시 세어 달라고 해 주세요.");
        }
        if (countedQty == null || countedQty.equals(aiCountedQty)) {
            throw new InoutException(ErrorCode.STOCK_COUNT_RECEIPT_NOT_APPLICABLE, "제출한 숫자와 영수증 숫자가 다른 품목만 바꿀 수 있습니다.");
        }
        return aiCountedQty - countedQty;
    }

    /** 검사(receiptCorrectionDelta)를 통과한 뒤 부른다. 반영된 줄이면 반영량(appliedDiff)도 함께 고친다. */
    public void correctToReceipt(User owner, int delta) {
        this.correctedFromQty = this.countedQty;
        this.countedQty = this.aiCountedQty;
        this.correctedBy = owner;
        this.correctedAt = LocalDateTime.now();
        if (this.appliedDiff != null) {
            this.appliedDiff += delta;
        }
    }

    public void markApplied(int diff) {
        this.appliedDiff = diff;
    }

    /** 실재고 - 출력 시점 시스템 수량. 세지 않은 줄은 null. */
    public Integer getDiff() {
        return countedQty == null ? null : countedQty - systemQty;
    }
}
