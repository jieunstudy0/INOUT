package com.jstudy.inout.stock.dto.admin;

import java.util.List;
import com.jstudy.inout.stock.dto.emp.StockHistoryResponse;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class StockDetailResponse {

    private Long itemId;
    
    private String itemName;
    
    private String categoryName;
    private Integer categoryId;
    private Long unitPrice;
    private String unitDescription;
    private String description;
    private String imageUrl;
    private Long vendorId;
    private String vendorName;
    /** 대체 협력사 id 목록 */
    private java.util.List<Long> backupVendorIds;
    /** 생산 공장 (없으면 null) */
    private Long factoryId;
    private String factoryName;
    private Integer leadTimeDays;
    private Boolean deleted;
    
    private Integer currentStock;
    
    private Integer minStockLevel;
    
    private String status;

    private List<StockHistoryResponse> history;

    private Long totalReceived; 
    
    private Long totalUsed;    
}
