package com.jstudy.inout.sales.repository;

import com.jstudy.inout.payment.entity.DepositHistory;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * 공급 매출 집계 (읽기만 한다).
 * 받은 돈은 예치금 거래 기록으로 센다. 발주 금액(order_request.total_price)은 반려·환불해도 줄지 않아 매출로 쓸 수 없다.
 * 충전(CHARGE)과 카드 취소는 점주가 맡긴 돈이 오간 것이라 세지 않는다.
 */
public interface SupplySalesRepository extends Repository<DepositHistory, Long> {

    interface Money {
        Long getPaid();

        Long getRefunded();
    }

    interface MonthMoney extends Money {
        Integer getYear();

        Integer getMonth();
    }

    interface StoreMoney extends Money {
        Long getStoreId();

        String getStoreName();
    }

    interface ItemSales {
        Long getItemId();

        String getItemName();

        String getUnit();

        Long getQuantity();

        Long getAmount();

        Long getKnownAmount();

        Long getCost();
    }

    String PAID = "COALESCE(SUM(CASE WHEN d.type = com.jstudy.inout.payment.entity.TransactionType.PAYMENT THEN d.amount ELSE 0L END), 0L)";
    String REFUNDED = "COALESCE(SUM(CASE WHEN d.type = com.jstudy.inout.payment.entity.TransactionType.REFUND THEN d.amount ELSE 0L END), 0L)";
    String IN_PERIOD = " d.type IN (com.jstudy.inout.payment.entity.TransactionType.PAYMENT, com.jstudy.inout.payment.entity.TransactionType.REFUND) "
            + "AND d.createdAt >= :from AND d.createdAt < :until ";

    @Query("SELECT " + PAID + " AS paid, " + REFUNDED + " AS refunded FROM DepositHistory d WHERE" + IN_PERIOD)
    Money sumMoney(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    @Query("SELECT YEAR(d.createdAt) AS year, MONTH(d.createdAt) AS month, " + PAID + " AS paid, " + REFUNDED + " AS refunded "
            + "FROM DepositHistory d WHERE" + IN_PERIOD + "GROUP BY YEAR(d.createdAt), MONTH(d.createdAt)")
    List<MonthMoney> sumMoneyByMonth(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    /** 거래가 없던 매장은 나오지 않는다. 매장이 연결되지 않은 예전 계좌도 빠지지 않게 LEFT JOIN */
    @Query("SELECT s.id AS storeId, s.name AS storeName, " + PAID + " AS paid, " + REFUNDED + " AS refunded "
            + "FROM DepositHistory d JOIN d.depositAccount a LEFT JOIN a.store s WHERE" + IN_PERIOD + "GROUP BY s.id, s.name")
    List<StoreMoney> sumMoneyByStore(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    /**
     * 본사가 승인해 매장으로 내보낸 상품. 배송 이상으로 환불한 수량은 뺀다.
     * 본사가 공장·협력사에 낸 입고 요청(HQ_PURCHASE)은 사 오는 것이라 세지 않는다.
     * knownAmount: amount 가운데 원가를 아는 품목의 금액. 원가를 모르는 품목을 0원으로 치면 이익이 부풀려진다.
     * cost: 본사 재고에서 나간 만큼의 원가 = 원가 × (발주 + 다시 보낸 수량 − 본사 재고로 되돌린 수량).
     *       파손돼 환불하거나 다시 보낸 물건도 본사가 이미 쓴 돈이라 뺀다.
     */
    @Query("SELECT i.itemId AS itemId, i.name AS itemName, i.unitDescription AS unit, "
            + "SUM(l.requestQuantity - COALESCE(l.refundedQuantity, 0)) AS quantity, "
            + "SUM((l.requestQuantity - COALESCE(l.refundedQuantity, 0)) * l.itemPriceSnapshot) AS amount, "
            + "SUM(CASE WHEN l.unitCost IS NULL THEN 0L ELSE (l.requestQuantity - COALESCE(l.refundedQuantity, 0)) * l.itemPriceSnapshot END) AS knownAmount, "
            + "SUM(l.unitCost * (l.requestQuantity + COALESCE(l.resentQuantity, 0) - COALESCE(l.returnedQuantity, 0))) AS cost "
            + "FROM OrderDetail l JOIN l.orderRequest o JOIN l.item i "
            + "WHERE l.status = com.jstudy.inout.order.entity.OrderDetailStatus.APPROVED "
            + "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) "
            + "AND COALESCE(l.shippedAt, o.processDate) >= :from AND COALESCE(l.shippedAt, o.processDate) < :until "
            + "GROUP BY i.itemId, i.name, i.unitDescription")
    List<ItemSales> sumShippedByItem(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);
}
