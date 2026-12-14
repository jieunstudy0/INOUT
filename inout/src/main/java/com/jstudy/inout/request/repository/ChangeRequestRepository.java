package com.jstudy.inout.request.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.jstudy.inout.request.dto.InboxCount;
import com.jstudy.inout.request.dto.InboxFilter;
import com.jstudy.inout.request.dto.StoreRequestFilter;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import jakarta.persistence.LockModeType;

public interface ChangeRequestRepository extends JpaRepository<ChangeRequest, Long> {

    /** 요청이 어느 단계인지 ({@link com.jstudy.inout.request.entity.RequestStep} 이름). 재고 신고인지는 ChangeRequest.isStockIssue와 같은 기준 */
    String STEP = "CASE WHEN r.status NOT IN (com.jstudy.inout.request.entity.ChangeRequestStatus.REQUESTED, " +
            "com.jstudy.inout.request.entity.ChangeRequestStatus.IN_PROGRESS) THEN 'FINISHED' " +
            "WHEN EXISTS (SELECT 1 FROM ChangeRequestItem i WHERE i.request = r AND i.confirmedQuantity IS NOT NULL) " +
            "OR EXISTS (SELECT 1 FROM ChangeRequestWrongItem w WHERE w.request = r AND w.confirmedQuantity IS NOT NULL) THEN 'COUNTED' " +
            "WHEN r.refType = com.jstudy.inout.request.entity.ChangeRequestRefType.ORDER " +
            "AND r.issueType <> com.jstudy.inout.request.entity.DeliveryIssueType.OTHER " +
            "AND EXISTS (SELECT 1 FROM Delivery d WHERE d.orderRequest.id = r.refId AND d.receivedAt IS NOT NULL) THEN 'RECEIVED' " +
            "ELSE 'REQUESTED' END";

    /** 매장이 보낸 요청 조건. 목록과 탭의 건수가 어긋나지 않게 같은 글자를 쓴다 */
    String STORE_REQUESTS = " WHERE (r.requester.id = :#{#f.userId()} " +
            "OR (:#{#f.mineOnly()} = FALSE AND r.store.id = :#{#f.storeId()} " +
            "AND (:#{#f.seesPersonal()} = TRUE OR r.category NOT IN :#{#f.personal()}))) " +
            "AND r.category IN :#{#f.view().categories()} " +
            "AND (:#{#f.view().byOwner()} IS NULL OR r.requestedByOwner = :#{#f.view().byOwner()}) " +
            "AND (:#{#f.stepName()} IS NULL OR " + STEP + " = :#{#f.stepName()}) ";

    /** 요청한 사람의 번호만. 엔티티를 먼저 읽어 두면 뒤에서 잠글 때 예전 상태가 그대로 쓰인다 */
    @Query("SELECT r.requester.id FROM ChangeRequest r WHERE r.id = :id")
    Optional<Long> findRequesterId(@Param("id") Long id);

    /** 매장이 보낸 요청: 같은 매장 직원·점주가 보낸 요청을 조건({@link StoreRequestFilter})에 맞춰 최근 것부터 */
    @Query(value = "SELECT r FROM ChangeRequest r JOIN FETCH r.requester" + STORE_REQUESTS + "ORDER BY r.id DESC",
           countQuery = "SELECT COUNT(r) FROM ChangeRequest r" + STORE_REQUESTS)
    Page<ChangeRequest> findStoreRequests(@Param("f") StoreRequestFilter filter, Pageable pageable);

    @Query("SELECT COUNT(r) FROM ChangeRequest r" + STORE_REQUESTS)
    long countStoreRequests(@Param("f") StoreRequestFilter filter);

    /** 점주 받은 요청함: 소속 매장의 점주 처리 요청. excluded가 있으면 그 종류를 뺀다 (예치금 충전 요청은 예치금 메뉴에서 따로 본다) */
    @Query(value = "SELECT r FROM ChangeRequest r JOIN FETCH r.requester " +
                   "WHERE r.store.id = :storeId AND r.handler = :handler AND r.status IN :statuses " +
                   "AND (:category IS NULL OR r.category = :category) AND (:excluded IS NULL OR r.category <> :excluded) " +
                   "ORDER BY r.id DESC",
           countQuery = "SELECT COUNT(r) FROM ChangeRequest r " +
                        "WHERE r.store.id = :storeId AND r.handler = :handler AND r.status IN :statuses " +
                        "AND (:category IS NULL OR r.category = :category) AND (:excluded IS NULL OR r.category <> :excluded)")
    Page<ChangeRequest> findStoreInbox(@Param("storeId") Long storeId,
                                       @Param("handler") ChangeRequestCategory.Handler handler,
                                       @Param("statuses") Collection<ChangeRequestStatus> statuses,
                                       @Param("category") ChangeRequestCategory category,
                                       @Param("excluded") ChangeRequestCategory excluded,
                                       Pageable pageable);

    /** 본사 받은 요청함의 조건. 목록과 전체 건수가 어긋나지 않게 같은 글자를 쓴다 */
    String HQ_INBOX = " WHERE r.handler = com.jstudy.inout.request.entity.ChangeRequestCategory.Handler.HQ " +
            "AND r.status IN :#{#f.statuses()} " +
            "AND (:#{#f.category()} IS NULL OR r.category = :#{#f.category()}) " +
            "AND (:#{#f.excluded()} IS NULL OR r.category <> :#{#f.excluded()}) " +
            "AND (:#{#f.issueType()} IS NULL OR r.issueType = :#{#f.issueType()}) " +
            "AND (:#{#f.storeId()} IS NULL OR r.store.id = :#{#f.storeId()}) " +
            "AND (:#{#f.orderId()} IS NULL OR (r.refType = com.jstudy.inout.request.entity.ChangeRequestRefType.ORDER " +
            "AND r.refId = :#{#f.orderId()})) ";

    /** 본사 받은 요청함: 모든 매장의 본사 처리 요청을 조건({@link InboxFilter})에 맞춰 최근 것부터 */
    @Query(value = "SELECT r FROM ChangeRequest r JOIN FETCH r.requester JOIN FETCH r.store" + HQ_INBOX + "ORDER BY r.id DESC",
           countQuery = "SELECT COUNT(r) FROM ChangeRequest r" + HQ_INBOX)
    Page<ChangeRequest> findHqInbox(@Param("f") InboxFilter filter, Pageable pageable);

    /** 본사가 처리할 이 종류의 요청을 오래 기다린 것부터 */
    @Query("SELECT r FROM ChangeRequest r JOIN FETCH r.store WHERE r.handler = com.jstudy.inout.request.entity.ChangeRequestCategory.Handler.HQ " +
           "AND r.category = :category AND r.status IN :statuses ORDER BY r.createdAt ASC, r.id ASC")
    List<ChangeRequest> findOldestForHq(@Param("category") ChangeRequestCategory category,
                                        @Param("statuses") Collection<ChangeRequestStatus> statuses, Pageable pageable);

    /** 본사 받은 요청함의 매장·종류별 건수 (매장 이름순) */
    @Query("SELECT new com.jstudy.inout.request.dto.InboxCount(s.id, s.name, r.category, r.issueType, COUNT(r), " +
           "SUM(CASE WHEN r.status IN (com.jstudy.inout.request.entity.ChangeRequestStatus.REQUESTED, " +
           "com.jstudy.inout.request.entity.ChangeRequestStatus.IN_PROGRESS) THEN 1 ELSE 0 END)) " +
           "FROM ChangeRequest r JOIN r.store s " +
           "WHERE r.handler = com.jstudy.inout.request.entity.ChangeRequestCategory.Handler.HQ " +
           "GROUP BY s.id, s.name, r.category, r.issueType ORDER BY s.name, s.id")
    List<InboxCount> countHqInbox();

    /**
     * 발주별 배송 이상 신고 개수: [발주 id, 전체 개수, 아직 처리 안 된(접수·처리 중) 개수].
     * 본사 배송 관리·수령 확인 목록에서 [이상 신고] 버튼을 붙일 때 쓴다.
     */
    @Query("SELECT r.refId, COUNT(r), " +
           "SUM(CASE WHEN r.status IN (com.jstudy.inout.request.entity.ChangeRequestStatus.REQUESTED, " +
           "com.jstudy.inout.request.entity.ChangeRequestStatus.IN_PROGRESS) THEN 1 ELSE 0 END) " +
           "FROM ChangeRequest r " +
           "WHERE r.category = com.jstudy.inout.request.entity.ChangeRequestCategory.DELIVERY_ISSUE " +
           "AND r.refType = com.jstudy.inout.request.entity.ChangeRequestRefType.ORDER AND r.refId IN :orderIds " +
           "GROUP BY r.refId")
    List<Object[]> countDeliveryIssuesByOrder(@Param("orderIds") Collection<Long> orderIds);

    /**
     * 한 발주의 아직 끝나지 않은 수량 부족·파손·오배송 신고 번호.
     * 여기서 바로 잠그지 않는다: MySQL은 조건을 찾느라 훑은 다른 발주의 신고까지 잠가서 교착 상태가 된다.
     * 번호를 받아 {@link #findByIdWithLock}으로 하나씩 잠근다.
     */
    @Query("SELECT r.id FROM ChangeRequest r WHERE r.refType = com.jstudy.inout.request.entity.ChangeRequestRefType.ORDER " +
           "AND r.refId = :orderId " +
           "AND r.issueType <> com.jstudy.inout.request.entity.DeliveryIssueType.OTHER " +
           "AND r.status IN (com.jstudy.inout.request.entity.ChangeRequestStatus.REQUESTED, " +
           "com.jstudy.inout.request.entity.ChangeRequestStatus.IN_PROGRESS) ORDER BY r.id")
    List<Long> findOpenStockIssueIds(@Param("orderId") Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ChangeRequest r WHERE r.id = :id")
    Optional<ChangeRequest> findByIdWithLock(@Param("id") Long id);
}
