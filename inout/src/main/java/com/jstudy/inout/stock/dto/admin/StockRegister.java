package com.jstudy.inout.stock.dto.admin;

import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class StockRegister {

    @NotBlank(message = "상품명은 필수입니다.")
    private String name;

    @NotNull(message = "카테고리 ID는 필수입니다.")
    private Integer categoryId;

    @NotNull(message = "단가는 필수입니다.")
    @Min(value = 0, message = "단가는 0원 이상이어야 합니다.")
    private Long unitPrice;

    @Min(value = 0, message = "최소 재고 수량은 0개 이상이어야 합니다.")
    private Integer minStockLevel;

    private String unitDescription;
    
    private String description;

    @Size(max = 255, message = "사진 경로가 너무 깁니다.")
    private String imageUrl;

    /** 협력사 id (없으면 기본 협력사·기본 리드타임) */
    private Long vendorId;

    /** 대체 협력사 id 목록. 없으면 대체 협력사 없음 (빈 목록 = 모두 지움) */
    private java.util.List<Long> backupVendorIds;

    /** 생산 공장 id (선택, 자체 공장만) */
    private Long factoryId;
    
    public Item toEntity(ItemCategory category) {
        return Item.builder()
                .name(this.name)
                .category(category)
                .unitPrice(this.unitPrice)
                .minStockLevel(this.minStockLevel != null ? this.minStockLevel : 0)
                .currentStock(0)
                .unitDescription(this.unitDescription)
                .description(this.description)
                .imageUrl(this.imageUrl)
                .build();
    }
}
