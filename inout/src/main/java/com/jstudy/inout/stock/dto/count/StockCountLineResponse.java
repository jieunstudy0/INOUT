package com.jstudy.inout.stock.dto.count;

import com.jstudy.inout.stock.entity.StockCountLine;
import com.jstudy.inout.stock.entity.StockCountReason;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class StockCountLineResponse {

    private Long lineId;
    private Long storeStockId;
    private Integer lineNo;
    private Long itemId;
    private String itemName;
    private String location;
    private String unitDescription;
    /** 출력 시점 매장 재고 (영수증에 찍힌 값) */
    private Integer systemQty;
    private Integer minStockLevel;
    private StockCountReason reason;
    private Integer aiCountedQty;
    private Boolean aiConfident;
    private Integer countedQty;
    /** 실재고 - 출력 시점 시스템 재고 */
    private Integer diff;
    private Integer appliedDiff;
    /** 점주가 영수증 값으로 정정했다면 정정 전(직원 제출) 값, 누가·언제 */
    private Integer correctedFromQty;
    private String correctedByName;
    private java.time.LocalDateTime correctedAt;
    /** 지금 매장 재고. 점주 확인 화면에서만 채운다. */
    private Integer currentStock;
    /** 이 실사표를 만든 뒤 다른 실사로 이미 고친 수량. 승인할 때 이만큼 빼고 반영한다. 점주 확인 화면에서만 채운다. */
    private int otherCountQty;
    /** 이 실사표보다 나중에 낸 실사로 이미 반영됐으면 그 제출 시각. 이 줄은 승인해도 재고를 바꾸지 않는다. 점주 확인 화면에서만 채운다. */
    private java.time.LocalDateTime newerCountedAt;
    /** 승인하면 바뀔 재고 = 지금 재고 + diff - otherCountQty (더 최근 실사가 있으면 지금 재고 그대로). 점주 확인 화면에서, 반영 전에만 채운다. */
    private Integer expectedAfterApply;

    public static StockCountLineResponse from(StockCountLine line, Integer currentStock, int otherCountQty,
                                              java.time.LocalDateTime newerCountedAt) {
        Integer diff = line.getDiff();
        Integer expected = null;
        if (currentStock != null && diff != null && line.getAppliedDiff() == null) {
            expected = newerCountedAt != null ? currentStock : currentStock + diff - otherCountQty;
        }
        return StockCountLineResponse.builder()
                .lineId(line.getId())
                .storeStockId(line.getStoreStock().getId())
                .lineNo(line.getLineNo())
                .itemId(line.getItemId())
                .itemName(line.getItemName())
                .location(line.getLocation())
                .unitDescription(line.getUnitDescription())
                .systemQty(line.getSystemQty())
                .minStockLevel(line.getMinStockLevel())
                .reason(line.getReason())
                .aiCountedQty(line.getAiCountedQty())
                .aiConfident(line.getAiConfident())
                .countedQty(line.getCountedQty())
                .diff(diff)
                .appliedDiff(line.getAppliedDiff())
                .correctedFromQty(line.getCorrectedFromQty())
                .correctedByName(line.getCorrectedBy() != null ? line.getCorrectedBy().getName() : null)
                .correctedAt(line.getCorrectedAt())
                .currentStock(currentStock)
                .otherCountQty(otherCountQty)
                .newerCountedAt(newerCountedAt)
                .expectedAfterApply(expected)
                .build();
    }
}
