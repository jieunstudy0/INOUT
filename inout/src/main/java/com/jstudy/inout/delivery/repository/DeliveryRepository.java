package com.jstudy.inout.delivery.repository;

import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import jakarta.persistence.LockModeType;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeliveryRepository extends JpaRepository<Delivery, Long> {

    Optional<Delivery> findByOrderRequest_Id(Long orderId);

    /** 본사 배송 상세: 발주와 발주한 사람·매장·협력사·승인한 사람·받은 사람을 함께 */
    @Query("""
            SELECT d FROM Delivery d
            JOIN FETCH d.orderRequest o
            JOIN FETCH o.requestUser u
            LEFT JOIN FETCH u.store
            LEFT JOIN FETCH o.vendor
            LEFT JOIN FETCH o.processUser
            LEFT JOIN FETCH d.receivedBy
            WHERE o.id = :orderId
            """)
    Optional<Delivery> findDetailByOrderId(@Param("orderId") Long orderId);

    @Query("""
            SELECT d
            FROM Delivery d
            JOIN FETCH d.orderRequest o
            WHERE d.trackingNumber = :trackingNumber
            ORDER BY d.id DESC
            """)
    List<Delivery> findAllByTrackingNumberWithOrder(@Param("trackingNumber") String trackingNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Delivery d where d.orderRequest.id = :orderId")
    Optional<Delivery> findByOrderIdForUpdate(@Param("orderId") Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Delivery d join fetch d.orderRequest where d.id = :deliveryId")
    Optional<Delivery> findByIdForUpdate(@Param("deliveryId") Long deliveryId);
    
    List<Delivery> findByStatusAndShippedAtBefore(DeliveryStatus status, LocalDateTime shippedAt);

    /**
     * 매장이 아직 수령 확인하지 않은 배송: 배송 중이거나, 기준 시각 이후 배송 완료된 것.
     * 그리고 이미 받았지만 본사가 부족분을 보충 발송한 배송 (보충분 수령 확인).
     * (기능 도입 전 오래전에 완료된 배송까지 수령 대상으로 뜨지 않게 기간을 둔다.)
     */
    @Query("""
            SELECT d FROM Delivery d
            JOIN FETCH d.orderRequest o
            JOIN FETCH o.requestUser u
            WHERE u.store.id = :storeId
              AND ((d.receivedAt IS NULL
                    AND (d.status = com.jstudy.inout.delivery.entity.DeliveryStatus.SHIPPING
                         OR (d.status = com.jstudy.inout.delivery.entity.DeliveryStatus.COMPLETED
                             AND d.deliveredAt >= :completedSince)))
                   OR d.resendShippedAt IS NOT NULL)
            ORDER BY d.id DESC
            """)
    List<Delivery> findPendingReceiptsByStore(@Param("storeId") Long storeId,
                                              @Param("completedSince") LocalDateTime completedSince);

    /** 매장으로 나가는 이 상태의 배송을 오래 기다린 것부터 */
    @Query("SELECT d FROM Delivery d JOIN FETCH d.orderRequest o JOIN FETCH o.requestUser u LEFT JOIN FETCH u.store " +
           "WHERE d.status = :status AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) " +
           "ORDER BY d.createdAt ASC, d.id ASC")
    List<Delivery> findOldestStoreDeliveries(@Param("status") DeliveryStatus status, Pageable pageable);

    List<Delivery> findByOrderRequest_IdIn(java.util.Collection<Long> orderIds);

    /**
     * 본사 [수령 확인]: 매장이 수령 확인을 마친 배송 (본사 구매 발주의 본사 창고 입고는 뺀다).
     * orderId가 있으면 그 발주 한 건, storeId가 있으면 그 지점만(0 = 지점이 없어진 직원의 발주), shortOnly면 덜 받은 품목이 있는 것만.
     * 확인할 것(덜 받았거나 처리 안 한 이상 신고가 있는 것)이 먼저, 그 안에서 최근에 받은 순.
     */
    @Query(value = """
                    SELECT d FROM Delivery d
                    JOIN FETCH d.orderRequest o
                    JOIN FETCH o.requestUser u
                    LEFT JOIN FETCH u.store
                    LEFT JOIN FETCH d.receivedBy
                    WHERE d.receivedAt IS NOT NULL
                      AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)
                      AND (:orderId IS NULL OR o.id = :orderId)
                      AND (:storeId IS NULL OR u.store.id = :storeId OR (:storeId = 0 AND u.store.id IS NULL))
                      AND (:shortOnly = false OR EXISTS (
                            SELECT od.orderDetailId FROM OrderDetail od
                            WHERE od.orderRequest = o
                              AND od.status = com.jstudy.inout.order.entity.OrderDetailStatus.APPROVED
                              AND od.receivedQuantity + COALESCE(od.refundedQuantity, 0) < od.requestQuantity))
                    ORDER BY CASE WHEN EXISTS (
                            SELECT od2.orderDetailId FROM OrderDetail od2
                            WHERE od2.orderRequest = o
                              AND od2.status = com.jstudy.inout.order.entity.OrderDetailStatus.APPROVED
                              AND od2.receivedQuantity + COALESCE(od2.refundedQuantity, 0) < od2.requestQuantity)
                        OR EXISTS (
                            SELECT r.id FROM ChangeRequest r
                            WHERE r.refId = o.id
                              AND r.refType = com.jstudy.inout.request.entity.ChangeRequestRefType.ORDER
                              AND r.category = com.jstudy.inout.request.entity.ChangeRequestCategory.DELIVERY_ISSUE
                              AND r.status IN (com.jstudy.inout.request.entity.ChangeRequestStatus.REQUESTED,
                                               com.jstudy.inout.request.entity.ChangeRequestStatus.IN_PROGRESS))
                        THEN 0 ELSE 1 END, d.receivedAt DESC, d.id DESC
                    """,
           countQuery = """
                    SELECT COUNT(d) FROM Delivery d
                    JOIN d.orderRequest o
                    JOIN o.requestUser u
                    WHERE d.receivedAt IS NOT NULL
                      AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)
                      AND (:orderId IS NULL OR o.id = :orderId)
                      AND (:storeId IS NULL OR u.store.id = :storeId OR (:storeId = 0 AND u.store.id IS NULL))
                      AND (:shortOnly = false OR EXISTS (
                            SELECT od.orderDetailId FROM OrderDetail od
                            WHERE od.orderRequest = o
                              AND od.status = com.jstudy.inout.order.entity.OrderDetailStatus.APPROVED
                              AND od.receivedQuantity + COALESCE(od.refundedQuantity, 0) < od.requestQuantity))
                    """)
    Page<Delivery> findStoreReceipts(@Param("orderId") Long orderId,
                                     @Param("storeId") Long storeId,
                                     @Param("shortOnly") boolean shortOnly,
                                     Pageable pageable);

    /** 지점별 수령 확인: [지점 id, 이름, 수령 확인한 배송 수, 최근 수령]. 배송은 있지만 아직 하나도 확인하지 않은 지점도 0으로 나온다 */
    @Query("""
            SELECT s.id, s.name, SUM(CASE WHEN d.receivedAt IS NOT NULL THEN 1 ELSE 0 END), MAX(d.receivedAt)
            FROM Delivery d JOIN d.orderRequest o JOIN o.requestUser u LEFT JOIN u.store s
            WHERE (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)
            GROUP BY s.id, s.name
            """)
    List<Object[]> summarizeReceiptsByStore();

    /** 지점별 덜 받은 발주 수: [지점 id, 개수] */
    @Query("""
            SELECT s.id, COUNT(d)
            FROM Delivery d JOIN d.orderRequest o JOIN o.requestUser u LEFT JOIN u.store s
            WHERE d.receivedAt IS NOT NULL
              AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)
              AND EXISTS (SELECT od.orderDetailId FROM OrderDetail od
                          WHERE od.orderRequest = o
                            AND od.status = com.jstudy.inout.order.entity.OrderDetailStatus.APPROVED
                            AND od.receivedQuantity + COALESCE(od.refundedQuantity, 0) < od.requestQuantity)
            GROUP BY s.id
            """)
    List<Object[]> countShortReceiptsByStore();

    /** 지점별 아직 처리 안 한 배송 이상 신고 수 (수령 확인한 발주의 신고만): [지점 id, 개수] */
    @Query("""
            SELECT s.id, COUNT(r)
            FROM ChangeRequest r, Delivery d JOIN d.orderRequest o JOIN o.requestUser u LEFT JOIN u.store s
            WHERE r.refId = o.id
              AND r.refType = com.jstudy.inout.request.entity.ChangeRequestRefType.ORDER
              AND r.category = com.jstudy.inout.request.entity.ChangeRequestCategory.DELIVERY_ISSUE
              AND r.status IN (com.jstudy.inout.request.entity.ChangeRequestStatus.REQUESTED,
                               com.jstudy.inout.request.entity.ChangeRequestStatus.IN_PROGRESS)
              AND d.receivedAt IS NOT NULL
              AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)
            GROUP BY s.id
            """)
    List<Object[]> countOpenIssuesByStore();

    @Query(value = "SELECT d FROM Delivery d JOIN FETCH d.orderRequest o JOIN FETCH o.requestUser u LEFT JOIN FETCH u.store WHERE d.status = :status AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)",
           countQuery = "SELECT COUNT(d) FROM Delivery d JOIN d.orderRequest o WHERE d.status = :status AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)")
    Page<Delivery> findByStatusWithOrder(@Param("status") DeliveryStatus status, Pageable pageable);

    @Query(value = "SELECT d FROM Delivery d JOIN FETCH d.orderRequest o JOIN FETCH o.requestUser u LEFT JOIN FETCH u.store WHERE (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)",
           countQuery = "SELECT COUNT(d) FROM Delivery d JOIN d.orderRequest o WHERE (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)")
    Page<Delivery> findAllWithOrder(Pageable pageable);

    /**
     * 본사 배송 관리 검색: 주문번호가 같거나, 수령인·운송장 번호·연락처에 검색어가 들어간 배송.
     * pattern은 소문자 + 앞뒤 %, 그리고 %·_·! 를 ! 로 이스케이프한 값이다 (SearchKeyword.pattern).
     * status가 null이면 모든 상태.
     */
    @Query(value = """
                    SELECT d FROM Delivery d
                    JOIN FETCH d.orderRequest o
                    JOIN FETCH o.requestUser u
                    LEFT JOIN FETCH u.store
                    WHERE (:status IS NULL OR d.status = :status)
                      AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)
                      AND (o.id = :orderId
                           OR LOWER(d.receiverName) LIKE :pattern ESCAPE '!'
                           OR LOWER(d.trackingNumber) LIKE :pattern ESCAPE '!'
                           OR d.receiverPhone LIKE :pattern ESCAPE '!')
                    """,
           countQuery = """
                    SELECT COUNT(d) FROM Delivery d
                    JOIN d.orderRequest o
                    WHERE (:status IS NULL OR d.status = :status)
                      AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)
                      AND (o.id = :orderId
                           OR LOWER(d.receiverName) LIKE :pattern ESCAPE '!'
                           OR LOWER(d.trackingNumber) LIKE :pattern ESCAPE '!'
                           OR d.receiverPhone LIKE :pattern ESCAPE '!')
                    """)
    Page<Delivery> searchWithOrder(@Param("status") DeliveryStatus status,
                                   @Param("orderId") Long orderId,
                                   @Param("pattern") String pattern,
                                   Pageable pageable);

    @Query(
            value = """
                    SELECT d
                    FROM Delivery d
                    JOIN FETCH d.orderRequest o
                    JOIN FETCH o.requestUser u
                    JOIN FETCH u.store s
                    WHERE s.id = :storeId
                    """,
            countQuery = """
                    SELECT COUNT(d)
                    FROM Delivery d
                    JOIN d.orderRequest o
                    JOIN o.requestUser u
                    JOIN u.store s
                    WHERE s.id = :storeId
                    """)
    Page<Delivery> findByStoreIdWithOrder(@Param("storeId") Long storeId, Pageable pageable);

    @Query(
            value = """
                    SELECT d
                    FROM Delivery d
                    JOIN FETCH d.orderRequest o
                    JOIN FETCH o.requestUser u
                    JOIN FETCH u.store s
                    WHERE s.id = :storeId AND d.status = :status
                    """,
            countQuery = """
                    SELECT COUNT(d)
                    FROM Delivery d
                    JOIN d.orderRequest o
                    JOIN o.requestUser u
                    JOIN u.store s
                    WHERE s.id = :storeId AND d.status = :status
                    """)
    Page<Delivery> findByStoreIdAndStatusWithOrder(
            @Param("storeId") Long storeId,
            @Param("status") DeliveryStatus status,
            Pageable pageable);

    @Query("""
            SELECT COUNT(d)
            FROM Delivery d
            JOIN d.orderRequest o
            JOIN o.requestUser u
            JOIN u.store s
            WHERE s.id = :storeId AND d.status = :status
            """)
    long countByStoreIdAndStatus(@Param("storeId") Long storeId, @Param("status") DeliveryStatus status);

    /** 기준 시각 이후 매장에 도착한 배송 */
    @Query("SELECT COUNT(d) FROM Delivery d WHERE d.orderRequest.requestUser.store.id = :storeId " +
           "AND d.status = com.jstudy.inout.delivery.entity.DeliveryStatus.COMPLETED AND d.deliveredAt >= :since")
    long countArrivedByStore(@Param("storeId") Long storeId, @Param("since") LocalDateTime since);
}
