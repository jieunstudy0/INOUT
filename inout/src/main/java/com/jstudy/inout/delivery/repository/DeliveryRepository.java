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

    List<Delivery> findByOrderRequest_IdIn(java.util.Collection<Long> orderIds);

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

    long countByStatus(DeliveryStatus status);

    @Query(
            value = """
                    SELECT d
                    FROM Delivery d
                    JOIN FETCH d.orderRequest o
                    JOIN FETCH o.requestUser u
                    WHERE u.id = :userId
                    """,
            countQuery = """
                    SELECT COUNT(d)
                    FROM Delivery d
                    JOIN d.orderRequest o
                    JOIN o.requestUser u
                    WHERE u.id = :userId
                    """)
    Page<Delivery> findByUserIdWithOrder(@Param("userId") Long userId, Pageable pageable);

    @Query(
            value = """
                    SELECT d
                    FROM Delivery d
                    JOIN FETCH d.orderRequest o
                    JOIN FETCH o.requestUser u
                    WHERE u.id = :userId AND d.status = :status
                    """,
            countQuery = """
                    SELECT COUNT(d)
                    FROM Delivery d
                    JOIN d.orderRequest o
                    JOIN o.requestUser u
                    WHERE u.id = :userId AND d.status = :status
                    """)
    Page<Delivery> findByUserIdAndStatusWithOrder(
            @Param("userId") Long userId,
            @Param("status") DeliveryStatus status,
            Pageable pageable);
}
