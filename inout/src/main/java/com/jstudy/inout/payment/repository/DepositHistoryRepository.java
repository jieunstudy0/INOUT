package com.jstudy.inout.payment.repository;

import com.jstudy.inout.payment.entity.DepositHistory;
import java.time.LocalDateTime;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DepositHistoryRepository extends JpaRepository<DepositHistory, Long> {
    
    Page<DepositHistory> findByDepositAccountIdOrderByCreatedAtDesc(Long depositAccountId, Pageable pageable);

    /** 한 매장 계좌에서 이 발주와 이어진 거래 (예전 기록은 DepositHistorySourceRunner가 발주 번호를 채운다) */
    java.util.List<DepositHistory> findByDepositAccountIdAndRelatedOrderIdOrderByCreatedAtAscIdAsc(Long depositAccountId, Long relatedOrderId);

    boolean existsByRelatedOrderIdAndType(Long relatedOrderId, com.jstudy.inout.payment.entity.TransactionType type);

    /** 원래 건 칸이 비어 있는 예전 거래 */
    java.util.List<DepositHistory> findBySourceTypeIsNullOrderByIdAsc(Pageable pageable);

    /**
     * 기간 안에 매장에 새로 들어온 돈(until은 포함하지 않는다): 충전 − 카드로 돌려준 충전 + 카드 취소 실패로 되돌린 돈.
     * 카드 취소가 거절되면 CARD_CANCEL(−)과 CARD_CANCEL_REVERT(+)가 같이 남아 서로 지워진다.
     */
    @Query("SELECT COALESCE(SUM(CASE WHEN d.type = com.jstudy.inout.payment.entity.TransactionType.CARD_CANCEL " +
           "THEN -d.amount ELSE d.amount END), 0) FROM DepositHistory d " +
           "WHERE d.type IN (com.jstudy.inout.payment.entity.TransactionType.CHARGE, " +
           "com.jstudy.inout.payment.entity.TransactionType.CARD_CANCEL, " +
           "com.jstudy.inout.payment.entity.TransactionType.CARD_CANCEL_REVERT) " +
           "AND d.createdAt >= :from AND d.createdAt < :until")
    long sumCharge(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    @Query("SELECT COALESCE(SUM(d.amount), 0) FROM DepositHistory d " +
           "WHERE d.type = 'PAYMENT' " +
           "AND d.createdAt >= :from AND d.createdAt < :until")
    long sumUsage(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    // 계좌에 점주(user)가 없어도 빠지지 않게 LEFT JOIN, 가맹점 이름(매장명)·점주 이름 둘 다로 찾는다
    @Query(value = "SELECT d FROM DepositHistory d JOIN d.depositAccount a LEFT JOIN a.user u LEFT JOIN a.store s WHERE " +
           "(:storeId IS NULL OR s.id = :storeId) AND " +
           "(:type IS NULL OR :type = '' OR CAST(d.type AS string) = :type) AND " +
           "(:keyword IS NULL OR :keyword = '' OR s.name LIKE CONCAT('%', :keyword, '%') OR u.name LIKE CONCAT('%', :keyword, '%')) " +
           "ORDER BY d.createdAt DESC, d.id DESC",
           countQuery = "SELECT COUNT(d) FROM DepositHistory d JOIN d.depositAccount a LEFT JOIN a.user u LEFT JOIN a.store s WHERE " +
           "(:storeId IS NULL OR s.id = :storeId) AND " +
           "(:type IS NULL OR :type = '' OR CAST(d.type AS string) = :type) AND " +
           "(:keyword IS NULL OR :keyword = '' OR s.name LIKE CONCAT('%', :keyword, '%') OR u.name LIKE CONCAT('%', :keyword, '%'))")
    Page<DepositHistory> findAdminHistoriesByFilters(
            @Param("storeId") Long storeId,
            @Param("type") String type,
            @Param("keyword") String keyword,
            Pageable pageable);
}