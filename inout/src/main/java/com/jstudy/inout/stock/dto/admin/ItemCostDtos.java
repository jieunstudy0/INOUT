package com.jstudy.inout.stock.dto.admin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/** 본사 [매출 › 원가 관리] */
public final class ItemCostDtos {

    private static final long MAX_COST = 100_000_000L;

    private ItemCostDtos() {
    }

    /**
     * 상품 한 줄. unitPrice: 매장에 파는 값, stockCost: 지금 창고에 있는 재고의 평균 원가 (모르면 null).
     * suppliers: 들여올 수 있는 곳 (기본 공급처 먼저)
     */
    public record Row(Long itemId, String itemName, String unit, String categoryName, long unitPrice, int currentStock,
                      Long stockCost, List<SupplierCost> suppliers) {
    }

    /** unitCost: 아직 적지 않았으면 null. factory: 자체 공장 (매입가가 아니라 생산 원가) */
    public record SupplierCost(Long vendorId, String name, boolean factory, Long unitCost) {
    }

    /**
     * stockCost: 지금 재고의 원가를 바로잡을 때만 보낸다 (null = 그대로).
     * costs: 보낸 공급처만 바꾼다. unitCost가 null이면 그 공급처의 원가를 지운다
     */
    public record SaveRequest(
            @Min(value = 0, message = "원가는 0원 이상이어야 합니다.")
            @Max(value = MAX_COST, message = "원가는 1억 원 이하로 입력해 주세요.") Long stockCost,
            @NotNull(message = "공급처별 원가를 보내 주세요.") @Valid List<Cost> costs) {

        public record Cost(
                @NotNull(message = "공급처를 골라 주세요.") Long vendorId,
                @Min(value = 0, message = "원가는 0원 이상이어야 합니다.")
                @Max(value = MAX_COST, message = "원가는 1억 원 이하로 입력해 주세요.") Long unitCost) {
        }
    }
}
