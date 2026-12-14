package com.jstudy.inout.stock.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import com.jstudy.inout.common.entity.BaseTimeEntity;
import com.jstudy.inout.stock.exception.NotEnoughStockException;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.*;
import lombok.*;

@AllArgsConstructor
@NoArgsConstructor
@Builder
@Getter
@Entity
@Table(name = "item")
public class Item extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "item_id")
    private Long itemId;

    @Version
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id", nullable = false)
    private ItemCategory category;

    /** 이 상품을 사 오는 협력사. 없으면 기본 협력사·기본 리드타임(Vendor.DEFAULT_*)으로 본다 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendor_id")
    private Vendor vendor;

    /** 이 상품을 만드는 자체 공장 (선택). 있으면 입고 요청에서 공장에 생산 요청을 낼 수 있다 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "factory_id")
    private Vendor factory;

    /**
     * 대체 협력사 — 주 협력사(vendor) 말고도 이 상품을 파는 곳.
     * 입고 요청을 직접 쓸 때 입고까지 걸리는 날을 보고 골라 쓸 수 있다. AI 입고 초안은 주 협력사로 만든다.
     */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "item_backup_vendor",
            joinColumns = @JoinColumn(name = "item_id"),
            inverseJoinColumns = @JoinColumn(name = "vendor_id"))
    @Builder.Default
    private java.util.Set<Vendor> backupVendors = new java.util.HashSet<>();

    @Column(nullable = false, unique = true, length = 100)
    private String name;

    @Column(name = "unit_price", nullable = false)
    private Long unitPrice;

    /**
     * 지금 창고에 있는 재고의 한 개당 평균 원가. 원가를 적은 적이 없으면 null.
     * 같은 상품을 여러 값에 들여오면 나갈 때 어느 것이 나갔는지 구분할 수 없어, 받을 때마다 평균을 다시 낸다(이동평균).
     * 원 단위로 반올림하며 쌓으면 조금씩 어긋나므로 소수점 아래까지 둔다.
     */
    @Column(name = "average_cost", precision = 19, scale = 4)
    private BigDecimal averageCost;

    @Column(name = "current_stock", nullable = false)
    private Integer currentStock = 0;

    @Column(name = "min_stock_level", nullable = false)
    private Integer minStockLevel = 0;

    @Column(name = "unit_description", length = 100)
    private String unitDescription;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column
    private String description;

    /** 상품 사진 경로 (/uploads/...). 목록 카드·상세 화면에 보인다. */
    @Column(name = "image_url", length = 255)
    private String imageUrl;

    @Column(nullable = false)
    @Builder.Default
    private Boolean deleted = false;

    private LocalDateTime deletedAt;

    public void addStock(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("입고 수량은 1 이상이어야 합니다. quantity=" + quantity);
        }
        this.currentStock += quantity;
    }

    /**
     * 공장·협력사에서 받은 물건을 더하고 평균 원가를 다시 낸다: (있던 수량 × 평균 + 받은 수량 × 받은 원가) ÷ 합친 수량.
     * 받은 원가를 모르면(null) 있던 평균을 그대로 둔다. 있던 재고가 없거나 그 원가를 모르면 받은 원가가 새 평균이 된다.
     */
    public void receiveStock(int quantity, Long unitCost) {
        int before = currentStock;
        addStock(quantity);
        if (unitCost == null) {
            return;
        }
        BigDecimal cost = BigDecimal.valueOf(unitCost);
        this.averageCost = averageCost == null || before <= 0 ? cost
                : averageCost.multiply(BigDecimal.valueOf(before)).add(cost.multiply(BigDecimal.valueOf(quantity)))
                        .divide(BigDecimal.valueOf(currentStock), 4, RoundingMode.HALF_UP);
    }

    /** 지금 재고의 원가를 정하거나 바로잡는다 (본사 [원가 관리]) */
    public void correctAverageCost(long unitCost) {
        this.averageCost = BigDecimal.valueOf(unitCost);
    }

    /** 지금 재고 한 개의 원가 (원 단위로 반올림). 모르면 null */
    public Long stockUnitCost() {
        return averageCost == null ? null : averageCost.setScale(0, RoundingMode.HALF_UP).longValue();
    }


    public void removeStock(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("출고 수량은 1 이상이어야 합니다. quantity=" + quantity);
        }
        int restStock = this.currentStock - quantity;
        if (restStock < 0) {
            throw NotEnoughStockException.withCurrentStock(this.currentStock, quantity);
        }
        this.currentStock = restStock;
    }


    public void updateInfo(String name, ItemCategory category, Long unitPrice,
            Integer minStockLevel, String unitDescription, String description, String imageUrl) {
        this.name = name;
        this.category = category;
        this.unitPrice = unitPrice;
        this.minStockLevel = minStockLevel;
        this.unitDescription = unitDescription;
        this.description = description;
        this.imageUrl = imageUrl;
    }

    public void assignVendor(Vendor vendor) {
        this.vendor = vendor;
        // 주 협력사가 된 곳은 대체 목록에서 뺀다 (같은 곳이 두 번 보이지 않게)
        if (vendor != null) {
            backupVendors.removeIf(v -> v.getId().equals(vendor.getId()));
        }
    }

    /** 생산 공장을 정한다 (null = 없음). 공장인지는 서비스가 먼저 검사한다 */
    public void assignFactory(Vendor factory) {
        this.factory = factory;
    }

    /** 대체 협력사를 통째로 바꾼다. 주 협력사와 같은 곳은 넣지 않는다. */
    public void replaceBackupVendors(java.util.Collection<Vendor> vendors) {
        backupVendors.clear();
        for (Vendor v : vendors) {
            if (vendor == null || !vendor.getId().equals(v.getId())) {
                backupVendors.add(v);
            }
        }
    }

    /**
     * 이 상품을 그 협력사에서 살 수 있는지. vendorId가 null이면 "주 협력사"를 뜻한다.
     * 주 협력사가 없는 상품은 기본 협력사(null)에서만 산다.
     */
    public boolean canBuyFrom(Long vendorId) {
        if (vendorId == null) {
            return true;
        }
        if (vendor != null && vendor.getId().equals(vendorId)) {
            return true;
        }
        if (factory != null && factory.getId().equals(vendorId)) {
            return true;   // 자체 공장에 생산 요청
        }
        return backupVendors.stream().anyMatch(v -> v.getId().equals(vendorId));
    }

    /**
     * 기본 공급처: 자체 공장이 만드는 상품은 공장, 공장이 생산 중단이거나 만들지 않는 상품은 주 협력사(null = 기본 협력사).
     * 입고 요청 작성의 첫 선택과 AI 입고 제안이 모두 이 순서를 쓴다.
     */
    public Vendor defaultSupplier() {
        return factory != null && !factory.isPaused() ? factory : vendor;
    }

    /** 들여올 수 있는 곳 모두. 기본 공급처 먼저, 겹치지 않게 */
    public List<Vendor> suppliers() {
        Map<Long, Vendor> byId = new LinkedHashMap<>();
        Stream.concat(Stream.of(defaultSupplier(), factory, vendor).filter(Objects::nonNull),
                        backupVendors.stream().sorted(Comparator.comparing(Vendor::getName)))
                .forEach(v -> byId.putIfAbsent(v.getId(), v));
        return List.copyOf(byId.values());
    }

    /** 기본 공급처에 요청한 뒤 본사 창고에 도착하기까지 걸리는 날 */
    public int leadTimeDays() {
        return Vendor.leadTimeOf(defaultSupplier());
    }

    public void delete() {
        this.deleted = true;
        this.deletedAt = LocalDateTime.now();
    }
}