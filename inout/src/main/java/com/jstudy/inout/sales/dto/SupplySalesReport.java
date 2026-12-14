package com.jstudy.inout.sales.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 본사 [매출 › 공급 매출].
 * money·months·stores는 매장이 결제하고 환불받은 날 기준, goods·items는 본사가 승인해 내보낸 날 기준이다.
 * 그래서 결제했지만 아직 승인하지 않은 발주가 있으면 money.net과 goods.amount가 다르다.
 * months: 고른 기간과 상관없이 최근 6개월
 */
public record SupplySalesReport(LocalDate from, LocalDate to, Money money, Previous previous,
                                List<Month> months, List<StoreSales> stores, Goods goods, List<ItemSales> items) {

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

    /**
     * 내보낸 상품의 금액과 원가. unknownAmount: 원가를 몰라 이익에서 뺀 금액.
     * profit = 원가를 아는 금액 − 원가. 배송비·인건비는 빼지 않은 값이다. 원가를 하나도 모르면 cost·profit이 null
     */
    public record Goods(long amount, long unknownAmount, Long cost, Long profit) {
        public static Goods of(long amount, long knownAmount, Long cost) {
            return new Goods(amount, amount - knownAmount, cost, cost == null ? null : knownAmount - cost);
        }
    }

    public record ItemSales(Long itemId, String itemName, String unit, long quantity, Goods goods) {
    }
}
