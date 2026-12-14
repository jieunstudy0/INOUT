package com.jstudy.inout.stock.dto.emp;

import java.time.LocalDateTime;
import com.jstudy.inout.stock.entity.StockReceivingHistory;
import com.jstudy.inout.stock.entity.StockUsageHistory;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class StockHistoryResponse {
    
    private Long historyId;
    
    private String itemName;    
    
    private String type;    

    /** 들어오거나 나간 수량. 입고·사용 모두 양수다 (합계에 쓴다) */
    private Integer quantity;

    /** 재고가 바뀐 만큼: 입고는 +, 사용은 −. 화면은 이 값으로 부호를 붙인다 */
    private Integer changeQty;
    
    private LocalDateTime date;  

    private String status;    
    
    private String remarks;   

    private String workerName;  
    
    private Integer resultStock;  

    public static StockHistoryResponse from(StockReceivingHistory entity) {
        return StockHistoryResponse.builder()
                .historyId(entity.getHistoryId())
                .itemName(entity.getItem().getName())
                .type("입고")
                .quantity(entity.getReceivingQuantity())
                .changeQty(entity.getReceivingQuantity())
                .date(entity.getProcessDate())
                .status("완료")
                .remarks(entity.getMemo())
                .workerName(entity.getUser().getName())
                .resultStock(entity.getResultStock())
                .build();
    }

    public static StockHistoryResponse from(StockUsageHistory entity) {
        return StockHistoryResponse.builder()
                .historyId(entity.getHistoryId())
                .itemName(entity.getItem().getName())
                .type("사용")
                .quantity(entity.getUsageQuantity())
                .changeQty(-entity.getUsageQuantity())
                .date(entity.getProcessDate())
                .status("완료")
                .remarks(entity.getMemo())
                .workerName(entity.getUser().getName())
                .resultStock(entity.getResultStock())
                .build();
    }
}
