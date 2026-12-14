package com.jstudy.inout.sales.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 본사 [매출 › 공급 매출].
 * money·months·stores는 매장이 결제하고 환불받은 날 기준, items는 본사가 승인해 내보낸 날 기준이다.
 * months: 고른 기간과 상관없이 최근 6개월
 */
public record SupplySalesReport(LocalDate from, LocalDate to, Money money, Previous previous,
                                List<Month> months, List<StoreSales> stores, List<ItemSales> items) {

    /** net = 결제 − 환불. 지난달 발주를 이번 달에 환불하면 음수가 될 수 있다 */
    public record Money(long paid, long refunded, long net) {
        public static Money of(Long paid, Long refunded) {
            long p = paid == null ? 0 : paid;
            long r = refunded == null ? 0 : refunded;
            return new Money(p, r, p - r);
        }
    }

    /** 비교할 앞 기간과 그때의 순매출 */
    public record Previous(LocalDate from, LocalDate to, long net) {
    }

    /** month: 2026-12 */
    public record Month(String month, long totalAmount) {
    }

    public record StoreSales(Long storeId, String storeName, Money money) {
    }

    public record ItemSales(Long itemId, String itemName, String unit, long quantity, long amount) {
    }
}
