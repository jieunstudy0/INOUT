package com.jstudy.inout.stock.entity;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Entity
@Getter
@Table(name = "stock_receiving_history")
@SuperBuilder
@NoArgsConstructor
@AttributeOverrides({
    @AttributeOverride(name = "processDate", column = @Column(name = "process_date"))
})
public class StockReceivingHistory extends BaseStockHistory {
    private Integer receivingQuantity;

    /** 이번에 받은 물건의 한 개당 원가. 원가를 적지 않았거나 발주 없이 늘린 입고(기타 입고·재고 조정)면 null */
    @Column(name = "unit_cost")
    private Long unitCost;

    /** 로트 번호 (자체 공장 생산 입고만). 같은 날·같은 회차에 만든 묶음을 추적한다 */
    @Column(name = "lot_no", length = 40)
    private String lotNo;

    /** 유통기한 (자체 공장 생산 입고에서 적었을 때만) */
    @Column(name = "expiry_date")
    private java.time.LocalDate expiryDate;
}
