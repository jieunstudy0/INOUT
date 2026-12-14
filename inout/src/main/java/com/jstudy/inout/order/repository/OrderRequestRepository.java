package com.jstudy.inout.order.repository;

import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRequestRepository extends JpaRepository<OrderRequest, Long> {

    /** 매장 발주만 센다 (본사 입고 요청은 [입고]에서 따로 센다). status가 null이면 [발주 관리] 목록과 같이 직원 기안(REQUESTED)을 뺀 전부 */
    @Query("SELECT COUNT(o) FROM OrderRequest o WHERE (o.status = :status OR (:status IS NULL AND o.status <> com.jstudy.inout.order.entity.OrderStatus.REQUESTED)) AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)")
    long countStoreOrders(@Param("status") OrderStatus status);

    @EntityGraph(attributePaths = {"orderDetails", "orderDetails.item", "requestUser", "requestUser.store"})
    List<OrderRequest> findAllByRequestUser_IdOrderByRequestDateDesc(Long userId);

    @EntityGraph(attributePaths = {"orderDetails", "orderDetails.item", "requestUser", "requestUser.store"})
    List<OrderRequest> findAllByStatusOrderByRequestDateDesc(OrderStatus status);


	 @Query("SELECT DISTINCT o FROM OrderRequest o " +
	        "JOIN FETCH o.requestUser u " +
	        "LEFT JOIN FETCH u.store " +   // 본사 구매 발주는 매장 없는 본사 관리자가 만든다 (inner join이면 목록에서 빠짐)
	        "LEFT JOIN FETCH o.orderDetails d " +
	        "LEFT JOIN FETCH d.item " +
	        "ORDER BY o.requestDate DESC")
	 List<OrderRequest> findAllWithDetailsOrderByDateDesc();

	 String STAFF_ORDERS = "(:storeId IS NULL OR u.store.id = :storeId) AND (:userId IS NULL OR u.id = :userId) " +
	         "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)";

	 /** 본사 목록: 직원 미결제 기안(REQUESTED) 제외 */
	 @Query("SELECT DISTINCT o FROM OrderRequest o " +
	        "JOIN FETCH o.requestUser u " +
	        "LEFT JOIN FETCH u.store " +   // 본사 구매 발주는 매장 없는 본사 관리자가 만든다 (inner join이면 목록에서 빠짐)
	        "LEFT JOIN FETCH o.orderDetails d " +
	        "LEFT JOIN FETCH d.item " +
	        "WHERE o.status <> :excluded " +
	        "ORDER BY o.requestDate DESC")
	 List<OrderRequest> findAllHqVisibleWithDetailsOrderByDateDesc(
	         @Param("excluded") OrderStatus excluded);
	
	 @Query("SELECT DISTINCT o FROM OrderRequest o " +
	        "JOIN FETCH o.requestUser u " +
	        "LEFT JOIN FETCH u.store " +   // 본사 구매 발주는 매장 없는 본사 관리자가 만든다 (inner join이면 목록에서 빠짐)
	        "LEFT JOIN FETCH o.orderDetails d " +
	        "LEFT JOIN FETCH d.item " +
	        "WHERE o.status = :status " +
	        "ORDER BY o.requestDate DESC")
	 List<OrderRequest> findAllWithDetailsByStatusOrderByDateDesc(
	         @Param("status") OrderStatus status);

    @EntityGraph(attributePaths = {"requestUser", "requestUser.store", "orderDetails", "orderDetails.item"})
    @Query("select o from OrderRequest o where o.status = :status")
    List<OrderRequest> findAllWithDetailsByStatus(OrderStatus status);

    @EntityGraph(attributePaths = {"orderDetails", "orderDetails.item", "requestUser", "requestUser.store"})
    @Query("select o from OrderRequest o where o.id = :id")
    Optional<OrderRequest> findWithDetailsGraphById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrderRequest o where o.id = :id")
    Optional<OrderRequest> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = {"orderDetails", "orderDetails.item", "requestUser", "requestUser.store"})
    @Query("select o from OrderRequest o where o.id = :id")
    Optional<OrderRequest> findByIdForUpdateWithDetails(@Param("id") Long id);

    /** 아직 입고가 끝나지 않은 자체 공장 생산 요청 (공장 화면) */
    @Query("SELECT DISTINCT o FROM OrderRequest o JOIN FETCH o.vendor v LEFT JOIN FETCH o.orderDetails d LEFT JOIN FETCH d.item " +
           "WHERE o.orderType = com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE " +
           "AND o.status IN (com.jstudy.inout.order.entity.OrderStatus.APPROVED, com.jstudy.inout.order.entity.OrderStatus.PARTIAL) " +
           "AND v.type = com.jstudy.inout.stock.entity.VendorType.FACTORY ORDER BY o.requestDate DESC")
    List<OrderRequest> findOpenProductionRequests();

    /** 오늘 들어온 매장 발주. 금액 합계(sumTodayOrderAmount)와 같은 상태만 센다 (OrderStatus.SENT_TO_HQ) */
    @Query("SELECT COUNT(o) FROM OrderRequest o WHERE o.requestDate >= :startOfDay AND o.status IN :statuses AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)")
    long countTodayOrders(@Param("startOfDay") java.time.LocalDateTime startOfDay, @Param("statuses") Collection<OrderStatus> statuses);

    String DUE = "o.deliveryDueDate <= :until AND o.status IN :statuses " +
            "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) " +
            "AND NOT EXISTS (SELECT 1 FROM Delivery d WHERE d.orderRequest = o " +
            "AND d.status = com.jstudy.inout.delivery.entity.DeliveryStatus.COMPLETED)";

    @Query("SELECT COUNT(o) FROM OrderRequest o JOIN o.requestUser u WHERE u.store.id = :storeId AND o.status = :status")
    long countByStoreIdAndStatus(@Param("storeId") Long storeId, @Param("status") OrderStatus status);

    @EntityGraph(attributePaths = {"orderDetails", "orderDetails.item", "requestUser", "requestUser.store"})
    @Query("SELECT o FROM OrderRequest o JOIN o.requestUser u WHERE u.store.id = :storeId ORDER BY o.requestDate DESC")
    org.springframework.data.domain.Page<OrderRequest> findByStoreIdOrderByRequestDateDesc(
            @Param("storeId") Long storeId, org.springframework.data.domain.Pageable pageable);

    @EntityGraph(attributePaths = {"orderDetails", "orderDetails.item", "requestUser", "requestUser.store"})
    @Query("SELECT o FROM OrderRequest o JOIN o.requestUser u WHERE u.store.id = :storeId AND o.status = :status ORDER BY o.requestDate DESC")
    org.springframework.data.domain.Page<OrderRequest> findByStoreIdAndStatusOrderByRequestDateDesc(
            @Param("storeId") Long storeId,
            @Param("status") OrderStatus status,
            org.springframework.data.domain.Pageable pageable);

    @Query("SELECT COALESCE(SUM(o.totalPrice), 0) FROM OrderRequest o WHERE o.requestDate >= :startOfDay AND o.status IN :statuses AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)")
    Long sumTodayOrderAmount(@Param("startOfDay") java.time.LocalDateTime startOfDay,
                             @Param("statuses") java.util.List<com.jstudy.inout.order.entity.OrderStatus> statuses);

    @Query("SELECT o FROM OrderRequest o JOIN FETCH o.orderDetails WHERE o.id = :id")
    Optional<OrderRequest> findByIdWithDetails(@Param("id") Long id);

    /** 월별 매장 발주 금액 [연, 월, 합계]. 본사가 협력사·공장에 낸 입고 요청은 매장 발주가 아니므로 더하지 않는다 */
    @Query("SELECT YEAR(o.requestDate) as year, MONTH(o.requestDate) as month, SUM(o.totalPrice) as totalAmount " +
           "FROM OrderRequest o " +
           "WHERE o.status IN :statuses AND o.requestDate >= :startDate " +
           "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) " +
           "GROUP BY YEAR(o.requestDate), MONTH(o.requestDate) " +
           "ORDER BY year ASC, month ASC")
    List<Object[]> findMonthlyOrderAmountTrend(@Param("startDate") LocalDateTime startDate, @Param("statuses") Collection<OrderStatus> statuses);

    /** 매장별 발주 횟수. 본사가 낸 입고 요청과, 결제 전 기안·취소·반려한 발주는 세지 않는다 */
    @Query("SELECT COALESCE(s.name, '미지정 매장') as storeName, COUNT(o) as orderCount " +
           "FROM OrderRequest o JOIN o.requestUser u LEFT JOIN u.store s " +
           "WHERE o.requestDate >= :startDate AND o.status IN :statuses " +
           "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) " +
           "GROUP BY s.name " +
           "ORDER BY orderCount DESC, s.name ASC")
    List<Object[]> findTopStoreOrderFrequency(@Param("startDate") LocalDateTime startDate, @Param("statuses") Collection<OrderStatus> statuses,
                                              Pageable pageable);

    long countByStatus(OrderStatus status);

	 /**
	  * AI 자동 발주로 생성된 REQUESTED 초안만 반환.
	  * (isAiSuggested=true 인 OrderDetail이 1개 이상 존재하는 OrderRequest)
	  */
	 @Query("SELECT DISTINCT o FROM OrderRequest o " +
	        "JOIN FETCH o.requestUser u " +
	        "LEFT JOIN FETCH u.store " +
	        "LEFT JOIN FETCH o.orderDetails d " +
	        "LEFT JOIN FETCH d.item " +
	        "WHERE o.status = 'REQUESTED' " +
	        "AND EXISTS (SELECT 1 FROM OrderDetail d2 WHERE d2.orderRequest = o AND d2.isAiSuggested = true) " +
	        "ORDER BY o.requestDate DESC")
	 List<OrderRequest> findAllAiProposedOrderByDateDesc();

    @Query("SELECT COUNT(o) FROM OrderRequest o WHERE o.requestDate >= :startOfDay")
    long countTodayOrders(@Param("startOfDay") java.time.LocalDateTime startOfDay);

    @Query("SELECT COUNT(o) FROM OrderRequest o JOIN o.requestUser u WHERE u.store.id = :storeId AND o.requestDate >= :startOfDay")
    long countTodayOrdersByStoreId(@Param("storeId") Long storeId, @Param("startOfDay") java.time.LocalDateTime startOfDay);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"requestUser", "requestUser.store"})
    @Query("SELECT o FROM OrderRequest o ORDER BY o.requestDate DESC")
    java.util.List<OrderRequest> findRecentOrders(org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"requestUser", "requestUser.store"})
    @Query("SELECT o FROM OrderRequest o WHERE o.status = :status ORDER BY o.requestDate DESC")
    java.util.List<OrderRequest> findRecentOrdersByStatus(@Param("status") OrderStatus status, org.springframework.data.domain.Pageable pageable);

    @Query("SELECT YEAR(o.requestDate) as year, MONTH(o.requestDate) as month, SUM(o.totalPrice) as totalAmount " +
           "FROM OrderRequest o " +
           "WHERE o.status IN ('ORDERED', 'APPROVED', 'PARTIAL', 'PAID', 'COMPLETED') AND o.requestDate >= :startDate " +
           "GROUP BY YEAR(o.requestDate), MONTH(o.requestDate) " +
           "ORDER BY year ASC, month ASC")
    List<Object[]> findMonthlyOrderAmountTrend(@Param("startDate") LocalDateTime startDate);

    @Query("SELECT COALESCE(s.name, '미지정 매장') as storeName, COUNT(o) as orderCount " +
           "FROM OrderRequest o JOIN o.requestUser u LEFT JOIN u.store s " +
           "WHERE o.requestDate >= :startDate " +
           "GROUP BY s.name " +
           "ORDER BY orderCount DESC")
    List<Object[]> findTopStoreOrderFrequency(@Param("startDate") LocalDateTime startDate, Pageable pageable);

    long countByRequestUser_Id(Long userId);

    
    long countByRequestUser_IdAndStatus(Long userId, OrderStatus status);

    
    long countByRequestUser_IdAndStatusIn(Long userId, List<OrderStatus> statuses);

    List<OrderRequest> findAllByRequestUser_IdAndStatusInOrderByRequestDateDesc(
            Long userId, List<OrderStatus> statuses, Pageable pageable);
}
