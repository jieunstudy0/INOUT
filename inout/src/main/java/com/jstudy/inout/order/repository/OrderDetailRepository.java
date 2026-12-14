package com.jstudy.inout.order.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.jstudy.inout.order.entity.OrderDetail;

@Repository
public interface OrderDetailRepository extends JpaRepository<OrderDetail, Long> {

    /** 발주 한 건의 모든 품목(반려·대기 포함)을 상품과 함께 (본사 배송 상세) */
    @Query("SELECT od FROM OrderDetail od JOIN FETCH od.item WHERE od.orderRequest.id = :orderId ORDER BY od.orderDetailId")
    List<OrderDetail> findAllWithItemByOrderId(@Param("orderId") Long orderId);

    /** 여러 발주의 승인된 품목을 상품과 함께 한 번에 (본사 [수령 확인] 목록의 품목별 발주·수령 수량) */
    @Query("SELECT od FROM OrderDetail od JOIN FETCH od.item " +
           "WHERE od.orderRequest.id IN :orderIds " +
           "AND od.status = com.jstudy.inout.order.entity.OrderDetailStatus.APPROVED " +
           "ORDER BY od.orderDetailId")
    List<OrderDetail> findApprovedWithItemByOrderIds(@Param("orderIds") Collection<Long> orderIds);

    @EntityGraph(attributePaths = {"item", "orderRequest"})
    @Query("select od from OrderDetail od where od.orderDetailId = :detailId and od.orderRequest.id = :orderId")
    Optional<OrderDetail> findByOrderDetailIdAndOrderRequest_Id(
            @Param("detailId") Long orderDetailId,
            @Param("orderId") Long orderId);

    /** AI가 제안했고 아직 정하지 않은 본사 입고 품목 수. AI 어시스턴트가 만든 점주 발주 초안도 isAiSuggested라서 발주 종류로 거른다 */
    @Query("SELECT COUNT(d) FROM OrderDetail d " +
           "WHERE d.isAiSuggested = true " +
           "AND d.status = com.jstudy.inout.order.entity.OrderDetailStatus.WAITING " +
           "AND d.orderRequest.orderType = com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE")
    long countWaitingHqPurchaseDraftItems();

    /**
     * 기간 안에 본사가 승인해 매장으로 내보낸 수량을 상품별로 더한다 → [itemId, 수량].
     * 본사 구매 발주(AI 초안)는 들어오는 물건이라 빼고, 창고 조정·폐기 같은 기록은 처음부터 세지 않는다.
     */
    @Query("SELECT d.item.itemId, SUM(d.requestQuantity) FROM OrderDetail d JOIN d.orderRequest o " +
           "WHERE d.status = com.jstudy.inout.order.entity.OrderDetailStatus.APPROVED " +
           "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) " +
           "AND o.processDate >= :since " +
           "GROUP BY d.item.itemId")
    List<Object[]> sumShippedToStoresByItem(@Param("since") LocalDateTime since);

    /**
     * 본사가 이미 주문해 두고 아직 창고에 들어오지 않은 수량 (상품별) → [itemId, 수량].
     * 입고 제안(REQUESTED)·입고 대기(APPROVED·PARTIAL) 중인 본사 구매의 반려하지 않은 품목에서, 지금까지 받은 수량을 뺀다.
     * 입고 완료(COMPLETED)·반려·취소된 발주는 더 들어올 물건이 없으므로 세지 않는다.
     * AI 입고 초안이 같은 품목을 또 제안하지 않도록 "창고 재고 + 주문 중 수량"으로 계산하는 데 쓴다.
     */
    @Query("SELECT d.item.itemId, SUM(d.requestQuantity - COALESCE(d.receivedQuantity, 0)) FROM OrderDetail d JOIN d.orderRequest o " +
           "WHERE o.orderType = com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE " +
           "AND o.status IN (com.jstudy.inout.order.entity.OrderStatus.REQUESTED, " +
           "                 com.jstudy.inout.order.entity.OrderStatus.APPROVED, " +
           "                 com.jstudy.inout.order.entity.OrderStatus.PARTIAL) " +
           "AND d.status <> com.jstudy.inout.order.entity.OrderDetailStatus.REJECTED " +
           "GROUP BY d.item.itemId")
    List<Object[]> sumOnOrderHqPurchaseByItem();
}
