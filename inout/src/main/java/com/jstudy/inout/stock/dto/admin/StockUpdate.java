package com.jstudy.inout.stock.dto.admin;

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
public class StockUpdate {
	
    @NotBlank(message = "상품명은 필수입니다.")
    private String name;

    @NotNull(message = "카테고리 ID는 필수입니다.")
    private Integer categoryId;

    @NotNull(message = "단가는 필수입니다.")
    @Min(value = 0)
    private Long unitPrice;

    @Min(value = 0)
    private Integer minStockLevel;

    private String unitDescription;
    
    private String description;

    @Size(max = 255, message = "사진 경로가 너무 깁니다.")
    private String imageUrl;

    /** 협력사 id. 비워 두면(null) 지금 협력사를 그대로 둔다 (예전 화면이 보내지 않아도 지워지지 않게) */
    private Long vendorId;

    /** 대체 협력사 id 목록. 비워 두면(null) 그대로 둔다 (빈 목록 = 모두 지움) */
    private java.util.List<Long> backupVendorIds;

    /** 생산 공장 id. null = 그대로, 0 = 없앰, 그 밖 = 그 공장으로 (자체 공장만) */
    private Long factoryId;
    
}
