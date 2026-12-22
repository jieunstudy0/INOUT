package com.jstudy.inout.stock.dto.admin;

import java.time.LocalDateTime;
import com.jstudy.inout.stock.entity.Item;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 재고 부족·품절 알림 캐시(STOCK_ALERTS)에 담기는 값이다. Redis에서 다시 읽으려면 빈 생성자가 있어야 한다
 * (없으면 읽기에 매번 실패해 캐시가 동작하지 않고 DB를 다시 읽는다 — CacheValueRoundTripTest).
 */
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class StockAdminResponse {

    private Long itemId;
    
    private String categoryName;
    
    private String name;
    
    private Long unitPrice;
    
    private Integer currentStock;
    
    private Integer minStockLevel;
    
    private String unitDescription;

    private String description;

    private String imageUrl;
    
    private Boolean deleted; 
    
    private LocalDateTime createdAt;

    public static StockAdminResponse from(Item item) {
        return StockAdminResponse.builder()
                .itemId(item.getItemId())
                .categoryName(item.getCategory() != null ? item.getCategory().getCategoryName() : "미지정") // Null 방어 코드 추가
                .name(item.getName())
                .unitPrice(item.getUnitPrice())
                .currentStock(item.getCurrentStock())
                .minStockLevel(item.getMinStockLevel())
                .unitDescription(item.getUnitDescription())
                .description(item.getDescription())
                .imageUrl(item.getImageUrl())
                .deleted(item.getDeleted())
                .createdAt(item.getCreatedAt())
                .build();
    }
}
