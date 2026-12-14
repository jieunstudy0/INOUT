package com.jstudy.inout.stock.entity;

import com.jstudy.inout.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 상품을 어디서 얼마에 들여오는지 (한 개 기준): 협력사면 사 오는 값(매입가), 자체 공장이면 만드는 비용(생산 원가).
 * 매장에 파는 값({@link Item#getUnitPrice()})과 다르다. 같은 상품도 공급처마다 값이 다를 수 있어 상품에 두지 않고 따로 둔다.
 * 값이 바뀌면 다음 입고 요청부터 쓰이고, 이미 낸 요청과 지난 매출의 원가는 바뀌지 않는다.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "item_supply_cost",
        uniqueConstraints = @UniqueConstraint(name = "uk_item_supply_cost", columnNames = {"item_id", "vendor_id"}))
public class ItemSupplyCost extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "item_supply_cost_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_id", nullable = false)
    private Item item;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vendor_id", nullable = false)
    private Vendor vendor;

    @Column(name = "unit_cost", nullable = false)
    private Long unitCost;

    public ItemSupplyCost(Item item, Vendor vendor, long unitCost) {
        this.item = item;
        this.vendor = vendor;
        this.unitCost = unitCost;
    }

    public void changeUnitCost(long unitCost) {
        this.unitCost = unitCost;
    }
}
