package com.jstudy.inout.delivery.dto;

import java.time.LocalDateTime;

/**
 * 본사 [수령 확인 › 지점별] 한 줄.
 * storeId 0: 퇴사 등으로 지점이 없어진 직원의 발주 (어느 지점인지 알 수 없다)
 */
public record StoreReceiptSummary(Long storeId, String storeName, int receiptCount, int shortCount, int openIssueCount,
                                  LocalDateTime lastReceivedAt) {

    public static final long NO_STORE = 0L;
}
