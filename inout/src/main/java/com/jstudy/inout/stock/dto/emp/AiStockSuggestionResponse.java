package com.jstudy.inout.stock.dto.emp;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class AiStockSuggestionResponse {
    private Long itemId;
    private String itemName;
    /** 우리 매장 재고와 안전재고 */
    private Integer currentStock;
    private Integer minStockLevel;
    /** 이미 발주했고 아직 받지 않은 수량 */
    private Integer incomingQty;
    private Integer recommendQty;
    private String reason;
    private Long unitPrice;
    private Integer recentUsedQty;
}
