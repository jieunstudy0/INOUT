package com.jstudy.inout.payment.repository;

import com.jstudy.inout.payment.entity.CardCancelStatus;
import com.jstudy.inout.payment.entity.CardChargeCancel;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CardChargeCancelRepository extends JpaRepository<CardChargeCancel, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CardChargeCancel c where c.id = :id")
    Optional<CardChargeCancel> findByIdForUpdate(@Param("id") Long id);

    /**
     * 같은 결제의 끝나지 않은 취소 요청. 잠그며 읽는다 — 잠금 읽기는 트랜잭션 시작 때의 스냅숏이 아니라
     * 마지막으로 커밋된 행을 보므로, 결제 건 잠금을 기다렸다 들어온 두 번째 요청도 첫 요청을 본다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CardChargeCancel c where c.cardCharge.id = :chargeId and c.status in :statuses")
    List<CardChargeCancel> findActiveForUpdate(@Param("chargeId") Long cardChargeId, @Param("statuses") Collection<CardCancelStatus> statuses);

    /** 예치금 거래를 만든 취소 요청 (승인 때 뺀 거래 또는 실패로 되돌린 거래). 원래 건 칸이 생기기 전 기록을 채울 때 쓴다 */
    @EntityGraph(attributePaths = {"cardCharge", "requester", "processor"})
    Optional<CardChargeCancel> findFirstByDeductHistoryIdOrRevertHistoryId(Long deductHistoryId, Long revertHistoryId);

    @EntityGraph(attributePaths = {"requester", "processor"})
    List<CardChargeCancel> findByCardChargeIdInOrderByIdDesc(Collection<Long> cardChargeIds);

    /** 본사 목록. 전부 볼 때는 모든 상태를 넘긴다 */
    @EntityGraph(attributePaths = {"cardCharge", "store", "requester", "processor"})
    Page<CardChargeCancel> findByStatusInOrderByIdDesc(Collection<CardCancelStatus> statuses, Pageable pageable);

    long countByStatus(CardCancelStatus status);
}
