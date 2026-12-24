package com.jstudy.inout.payment.repository;

import com.jstudy.inout.payment.entity.CardCharge;
import com.jstudy.inout.payment.entity.CardChargeStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CardChargeRepository extends JpaRepository<CardCharge, Long> {

    /** 주문번호로 번호만 찾는다. 잠글 때는 이 번호로 잠근다 (조건으로 찾으면서 잠그지 않는다 — TROUBLESHOOTING 2.6) */
    @Query("select c.id from CardCharge c where c.orderId = :orderId")
    Optional<Long> findIdByOrderId(@Param("orderId") String orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CardCharge c where c.id = :id")
    Optional<CardCharge> findByIdForUpdate(@Param("id") Long id);

    Optional<CardCharge> findByOrderId(String orderId);

    /** 직원 충전 요청에 연결된 카드 충전 중 이 상태인 것이 있는지 (DepositChargeLinkGuard) */
    boolean existsByChangeRequestIdAndStatusIn(Long changeRequestId, java.util.Collection<CardChargeStatus> statuses);

    /**
     * 결제창만 열고 닫아 오래 '결제 대기'로 남은 주문을 실패로 닫는다. 결제사 승인을 요청한 적이 없어 돈은 나가지 않았다.
     * 상태 조건을 같은 문장에 넣어, 그 사이 승인을 시작한 주문(잠그고 '승인 중'으로 바꾼 것)은 건드리지 않는다.
     */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true)
    @Query("update CardCharge c set c.status = com.jstudy.inout.payment.entity.CardChargeStatus.FAILED, "
            + "c.failCode = 'EXPIRED', c.failMessage = :message "
            + "where c.status = com.jstudy.inout.payment.entity.CardChargeStatus.READY and c.createdAt < :before")
    int expireReady(@Param("before") java.time.LocalDateTime before, @Param("message") String message);

    /** 이 시각 전부터 '승인 중'에 멈춰 있는 주문. 오래된 것부터 (CardChargeReconcileScheduler) */
    @Query("select c from CardCharge c where c.status = com.jstudy.inout.payment.entity.CardChargeStatus.CONFIRMING "
            + "and c.updatedAt < :before order by c.id")
    List<CardCharge> findStuckConfirming(@Param("before") java.time.LocalDateTime before);

    boolean existsByChangeRequestIdAndStatusInAndIdNot(Long changeRequestId, java.util.Collection<CardChargeStatus> statuses, Long id);

    /** 매장의 충전이 끝난 카드 결제 (최근 것부터) — 점주 화면의 [카드 충전 내역] */
    List<CardCharge> findTop50ByStoreIdAndStatusOrderByIdDesc(Long storeId, CardChargeStatus status);
}
