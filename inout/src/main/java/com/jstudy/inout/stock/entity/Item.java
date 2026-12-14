package com.jstudy.inout.stock.entity;

import java.time.LocalDateTime;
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

    /** 기본 공급처에 요청한 뒤 본사 창고에 도착하기까지 걸리는 날 */
    public int leadTimeDays() {
        return Vendor.leadTimeOf(defaultSupplier());
    }

    public void delete() {
        this.deleted = true;
        this.deletedAt = LocalDateTime.now();
    }
}