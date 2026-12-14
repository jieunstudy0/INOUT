package com.jstudy.inout.stock.dto.count;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 승인 결과: 재고가 늘어난 상품 수, 줄어든 상품 수, 차이가 없던 상품 수, 더 최근 실사가 있어 건너뛴 상품 수, 함께 정리된 예전 실사표 수. */
@Getter
@AllArgsConstructor
public class StockCountApplyResponse {
    private int increasedCount;
    private int decreasedCount;
    private int unchangedCount;
    private int skippedCount;
    private int supersededSheetCount;
}
