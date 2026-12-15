package com.jstudy.inout.payment.repository;

import com.jstudy.inout.payment.entity.DepositHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DepositHistoryRepository extends JpaRepository<DepositHistory, Long> {
    
    Page<DepositHistory> findByDepositAccountIdOrderByCreatedAtDesc(Long depositAccountId, Pageable pageable);

    /**
     * 한 매장 계좌에서 이 발주와 이어졌을 수 있는 거래. 예전 환불은 발주 번호 칸이 비어 있어 설명의 "#번호"로도 찾는다.
     * "#25"가 "#2511"에도 걸리므로 부른 쪽에서 설명을 다시 읽어 걸러야 한다.
     */
    @Query("SELECT d FROM DepositHistory d WHERE d.depositAccount.id = :accountId " +
           "AND (d.relatedOrderId = :orderId OR d.description LIKE CONCAT('%#', :orderKey, '%')) ORDER BY d.createdAt, d.id")
    java.util.List<DepositHistory> findOrderMoneyCandidates(@Param("accountId") Long accountId,
            @Param("orderId") Long orderId, @Param("orderKey") String orderKey);

    /**
     * 이번 달 매장에 새로 들어온 돈: 충전 − 카드로 돌려준 충전 + 카드 취소 실패로 되돌린 돈.
     * 카드 취소가 거절되면 CARD_CANCEL(−)과 CARD_CANCEL_REVERT(+)가 같이 남아 서로 지워진다.
     */
    @Query("SELECT COALESCE(SUM(CASE WHEN d.type = com.jstudy.inout.payment.entity.TransactionType.CARD_CANCEL " +
           "THEN -d.amount ELSE d.amount END), 0) FROM DepositHistory d " +
           "WHERE d.type IN (com.jstudy.inout.payment.entity.TransactionType.CHARGE, " +
           "com.jstudy.inout.payment.entity.TransactionType.CARD_CANCEL, " +
           "com.jstudy.inout.payment.entity.TransactionType.CARD_CANCEL_REVERT) " +
           "AND YEAR(d.createdAt) = YEAR(CURRENT_DATE) " +
           "AND MONTH(d.createdAt) = MONTH(CURRENT_DATE)")
    long calculateMonthlyCharge();

    @Query("SELECT COALESCE(SUM(d.amount), 0) FROM DepositHistory d " +
           "WHERE d.type = 'PAYMENT' " +
           "AND YEAR(d.createdAt) = YEAR(CURRENT_DATE) " +
           "AND MONTH(d.createdAt) = MONTH(CURRENT_DATE)")
    long calculateMonthlyUsage();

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