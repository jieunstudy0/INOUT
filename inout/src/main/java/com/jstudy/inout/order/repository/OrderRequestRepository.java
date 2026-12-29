package com.jstudy.inout.order.repository;

import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    /** 한 사람이 올린 발주 중 이 상태인 것 (수정 요청에서 고를 발주) */
    @EntityGraph(attributePaths = {"orderDetails", "orderDetails.item"})
    List<OrderRequest> findByRequestUser_IdAndStatusInOrderByRequestDateDesc(Long userId, Collection<OrderStatus> statuses);

    @EntityGraph(attributePaths = {"orderDetails", "orderDetails.item", "requestUser", "requestUser.store"})
    List<OrderRequest> findAllByStatusOrderByRequestDateDesc(OrderStatus status);


	 @Query("SELECT DISTINCT o FROM OrderRequest o " +
	        "JOIN FETCH o.requestUser u " +
	        "LEFT JOIN FETCH u.store " +   // 본사 구매 발주는 매장 없는 본사 관리자가 만든다 (inner join이면 목록에서 빠짐)
	        "LEFT JOIN FETCH o.orderDetails d " +
	        "LEFT JOIN FETCH d.item " +
	        "ORDER BY o.requestDate DESC")
	 List<OrderRequest> findAllWithDetailsOrderByDateDesc();

	 /**
	  * 본사 [발주 관리] 한 쪽에 담을 매장 발주 번호. 품목(1:N)을 함께 가져오며 쪽을 나누면
	  * Hibernate가 전부 읽은 뒤 메모리에서 자르므로, 번호만 먼저 나누고 내용은 {@link #findAllWithDetailsByIdIn}으로 가져온다.
	  * pattern이 null이 아니면 주문번호(orderId)·요청자·매장·품목 이름 중 하나가 맞는 것만 (SearchKeyword).
	  */
	 @Query(value = """
	        SELECT o.id FROM OrderRequest o LEFT JOIN o.requestUser u LEFT JOIN u.store s
	        WHERE o.status IN :statuses
	          AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)
	          AND (:pattern IS NULL OR o.id = :orderId
	               OR LOWER(u.name) LIKE :pattern ESCAPE '!'
	               OR LOWER(s.name) LIKE :pattern ESCAPE '!'
	               OR EXISTS (SELECT 1 FROM OrderDetail d WHERE d.orderRequest = o AND LOWER(d.item.name) LIKE :pattern ESCAPE '!'))
	        ORDER BY o.requestDate DESC, o.id DESC
	        """,
	        countQuery = """
	        SELECT COUNT(o) FROM OrderRequest o LEFT JOIN o.requestUser u LEFT JOIN u.store s
	        WHERE o.status IN :statuses
	          AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)
	          AND (:pattern IS NULL OR o.id = :orderId
	               OR LOWER(u.name) LIKE :pattern ESCAPE '!'
	               OR LOWER(s.name) LIKE :pattern ESCAPE '!'
	               OR EXISTS (SELECT 1 FROM OrderDetail d WHERE d.orderRequest = o AND LOWER(d.item.name) LIKE :pattern ESCAPE '!'))
	        """)
	 Page<Long> findStoreOrderIds(@Param("statuses") Collection<OrderStatus> statuses, @Param("orderId") Long orderId,
	                              @Param("pattern") String pattern, Pageable pageable);

	 /** 직원 [발주 내역] 한 쪽에 담을 발주 번호, 최근 순. storeId면 그 매장 전부(점주·다른 직원이 올린 것 포함), userId면 그 사람이 올린 것만. 쓰지 않는 쪽은 null */
	 @Query(value = "SELECT o.id FROM OrderRequest o JOIN o.requestUser u WHERE " + STAFF_ORDERS + " ORDER BY o.requestDate DESC, o.id DESC",
	        countQuery = "SELECT COUNT(o) FROM OrderRequest o JOIN o.requestUser u WHERE " + STAFF_ORDERS)
	 Page<Long> findStaffOrderIds(@Param("storeId") Long storeId, @Param("userId") Long userId, Pageable pageable);

	 String STAFF_ORDERS = "(:storeId IS NULL OR u.store.id = :storeId) AND (:userId IS NULL OR u.id = :userId) " +
	         "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)";

	 @EntityGraph(attributePaths = {"orderDetails", "orderDetails.item", "requestUser", "requestUser.store"})
	 @Query("SELECT o FROM OrderRequest o WHERE o.id IN :ids")
	 List<OrderRequest> findAllWithDetailsByIdIn(@Param("ids") Collection<Long> ids);

	 /** 본사 [입고]: 공장·협력사에 낸 요청 전부 (AI 초안 포함), 최근에 요청한 순 */
	 @Query("SELECT DISTINCT o FROM OrderRequest o " +
	        "JOIN FETCH o.requestUser u " +
	        "LEFT JOIN FETCH o.vendor " +
	        "LEFT JOIN FETCH o.orderDetails d " +
	        "LEFT JOIN FETCH d.item " +
	        "WHERE o.orderType = com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE " +
	        "ORDER BY o.requestDate DESC, o.id DESC")
	 List<OrderRequest> findAllHqPurchasesWithDetails();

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

    /**
     * 발주와 발주 품목을 잠그면서 최신 값으로 읽는다.
     * - 상품(orderDetails.item)은 넣지 않는다. 함께 읽은 행은 모두 잠겨, 상품이 담긴 순서대로 잠기고 교착 상태가 된다.
     * - 품목을 나중에 따로 읽지 않는다. 트랜잭션이 먼저 읽은 것이 있으면 잠금을 기다리는 사이 바뀐 수량이 보이지 않는다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = "orderDetails")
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

    /**
     * 한 매장에서 다른 사람이 보냈고 아직 받지 않은 발주 중, 이 상품들이 하나라도 든 것 (최근 순).
     * 취소·반려된 발주와 본사가 반려한 품목은 뺀다. 수령 확인했거나 배송 완료 뒤 수령 기간(14일)이 지난 것도 이미 끝난 발주로 보고 뺀다.
     */
    @Query("SELECT DISTINCT o FROM OrderRequest o JOIN FETCH o.requestUser u JOIN FETCH o.orderDetails d JOIN FETCH d.item " +
           "WHERE u.store.id = :storeId AND u.id <> :userId " +
           "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) " +
           "AND o.status NOT IN (com.jstudy.inout.order.entity.OrderStatus.CANCELLED, com.jstudy.inout.order.entity.OrderStatus.REJECTED) " +
           "AND EXISTS (SELECT 1 FROM OrderDetail x WHERE x.orderRequest = o AND x.item.itemId IN :itemIds " +
           "AND x.status <> com.jstudy.inout.order.entity.OrderDetailStatus.REJECTED) " +
           "AND NOT EXISTS (SELECT 1 FROM Delivery v WHERE v.orderRequest = o AND (v.receivedAt IS NOT NULL " +
           "OR (v.status = com.jstudy.inout.delivery.entity.DeliveryStatus.COMPLETED AND v.deliveredAt < :completedSince))) " +
           "ORDER BY o.requestDate DESC, o.id DESC")
    List<OrderRequest> findOpenOrdersOfOthers(@Param("storeId") Long storeId, @Param("userId") Long userId,
                                              @Param("itemIds") Collection<Long> itemIds,
                                              @Param("completedSince") LocalDateTime completedSince);

    /** 한 매장이 보냈고 아직 받지 않은 상품별 수량. '아직 받지 않음'의 기준은 findOpenOrdersOfOthers와 같다. 줄마다 [상품 ID, 합계] */
    @Query("SELECT d.item.itemId, SUM(d.requestQuantity) FROM OrderDetail d JOIN d.orderRequest o " +
           "WHERE o.requestUser.store.id = :storeId " +
           "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) " +
           "AND o.status NOT IN (com.jstudy.inout.order.entity.OrderStatus.CANCELLED, com.jstudy.inout.order.entity.OrderStatus.REJECTED) " +
           "AND d.status <> com.jstudy.inout.order.entity.OrderDetailStatus.REJECTED " +
           "AND NOT EXISTS (SELECT 1 FROM Delivery v WHERE v.orderRequest = o AND (v.receivedAt IS NOT NULL " +
           "OR (v.status = com.jstudy.inout.delivery.entity.DeliveryStatus.COMPLETED AND v.deliveredAt < :completedSince))) " +
           "GROUP BY d.item.itemId")
    List<Object[]> sumOpenOrderQuantityByItem(@Param("storeId") Long storeId,
                                              @Param("completedSince") LocalDateTime completedSince);

    /** 점주가 결제할 직원 기안의 금액 합계 */
    @Query("SELECT COALESCE(SUM(o.totalPrice), 0) FROM OrderRequest o JOIN o.requestUser u " +
           "WHERE u.store.id = :storeId AND o.status = com.jstudy.inout.order.entity.OrderStatus.REQUESTED")
    long sumDraftAmountByStore(@Param("storeId") Long storeId);

    /** 한 매장이 from 이상 to 미만에 본사로 보낸 발주 금액 */
    @Query("SELECT COALESCE(SUM(o.totalPrice), 0) FROM OrderRequest o JOIN o.requestUser u " +
           "WHERE u.store.id = :storeId AND o.requestDate >= :from AND o.requestDate < :to AND o.status IN :statuses")
    long sumSentAmountByStore(@Param("storeId") Long storeId, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                              @Param("statuses") Collection<OrderStatus> statuses);

    /** 이 상태의 매장 발주를 오래 기다린 것부터 */
    @EntityGraph(attributePaths = {"requestUser", "requestUser.store"})
    @Query("SELECT o FROM OrderRequest o WHERE o.status = :status AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) " +
           "ORDER BY o.requestDate ASC, o.id ASC")
    List<OrderRequest> findOldestStoreOrders(@Param("status") OrderStatus status, Pageable pageable);

    /** 매장이 적은 배송 요청 기한이 until까지인데 아직 도착하지 않은 발주. 기한이 빠른 것(이미 지난 것)부터 */
    @EntityGraph(attributePaths = {"requestUser", "requestUser.store"})
    @Query(value = "SELECT o FROM OrderRequest o WHERE " + DUE + " ORDER BY o.deliveryDueDate ASC, o.id ASC",
           countQuery = "SELECT COUNT(o) FROM OrderRequest o WHERE " + DUE)
    Page<OrderRequest> findDueOrders(@Param("until") LocalDate until, @Param("statuses") Collection<OrderStatus> statuses, Pageable pageable);

    String DUE = "o.deliveryDueDate <= :until AND o.status IN :statuses " +
            "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) " +
            "AND NOT EXISTS (SELECT 1 FROM Delivery d WHERE d.orderRequest = o " +
            "AND d.status = com.jstudy.inout.delivery.entity.DeliveryStatus.COMPLETED)";

    /** 본사가 아직 정하지 않은 품목이 남은 부분 처리 발주. 모두 정해진 부분 처리는 할 일이 아니다 */
    @Query("SELECT COUNT(o) FROM OrderRequest o WHERE o.status = com.jstudy.inout.order.entity.OrderStatus.PARTIAL " +
           "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) " +
           "AND EXISTS (SELECT 1 FROM OrderDetail d WHERE d.orderRequest = o AND d.status IN (" +
           "com.jstudy.inout.order.entity.OrderDetailStatus.WAITING, com.jstudy.inout.order.entity.OrderDetailStatus.DELAYED))")
    long countUndecidedPartialOrders();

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

    /** 기간 안에 매장이 본사로 보낸 발주 금액. 본사가 협력사·공장에 낸 입고 요청은 매장 발주가 아니라 세지 않는다. until은 포함하지 않는다 */
    @Query("SELECT COALESCE(SUM(o.totalPrice), 0L) FROM OrderRequest o " +
           "WHERE o.status IN :statuses AND o.requestDate >= :from AND o.requestDate < :until " +
           "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)")
    long sumStoreOrderAmount(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until,
                             @Param("statuses") Collection<OrderStatus> statuses);

    /**
     * 이번 달까지 months달의 월별 매장 발주 금액 (오래된 달부터, 발주가 없던 달은 0).
     * DB에는 시각이 UTC로 저장돼 있어, 쿼리에서 YEAR()·MONTH()로 나누면 매달 1일 0~9시 발주가 앞 달로 들어간다.
     */
    default Map<YearMonth, Long> sumStoreOrderAmountByMonth(int months, Collection<OrderStatus> statuses) {
        Map<YearMonth, Long> amounts = new LinkedHashMap<>();
        YearMonth thisMonth = YearMonth.now();
        for (int ago = months - 1; ago >= 0; ago--) {
            YearMonth month = thisMonth.minusMonths(ago);
            amounts.put(month, sumStoreOrderAmount(month.atDay(1).atStartOfDay(), month.plusMonths(1).atDay(1).atStartOfDay(), statuses));
        }
        return amounts;
    }

    /** 매장별 발주 횟수. 본사가 낸 입고 요청과, 결제 전 기안·취소·반려한 발주는 세지 않는다 */
    @Query("SELECT COALESCE(s.name, '미지정 매장') as storeName, COUNT(o) as orderCount " +
           "FROM OrderRequest o JOIN o.requestUser u LEFT JOIN u.store s " +
           "WHERE o.requestDate >= :startDate AND o.status IN :statuses " +
           "AND (o.orderType IS NULL OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE) " +
           "GROUP BY s.name " +
           "ORDER BY orderCount DESC, s.name ASC")
    List<Object[]> findTopStoreOrderFrequency(@Param("startDate") LocalDateTime startDate, @Param("statuses") Collection<OrderStatus> statuses,
                                              Pageable pageable);
}
