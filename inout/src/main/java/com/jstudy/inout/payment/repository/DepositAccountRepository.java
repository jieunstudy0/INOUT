package com.jstudy.inout.payment.repository;

import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import com.jstudy.inout.payment.entity.DepositAccount;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DepositAccountRepository extends JpaRepository<DepositAccount, Long> {

	Optional<DepositAccount> findByUserId(Long userId);
	Optional<DepositAccount> findByStoreId(Long storeId);

    // 잠글 때는 findByStoreId로 읽은 뒤 기본 키로 잠근다 (DepositService.lockAccountOfStore — TROUBLESHOOTING 2.6)

    @Query("SELECT COALESCE(SUM(da.balance), 0) FROM DepositAccount da")
    long calculateTotalDepositBalance();
 
    @Query("SELECT da FROM DepositAccount da JOIN FETCH da.user u LEFT JOIN FETCH u.store")
    List<DepositAccount> findAllWithUserAndStore();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from DepositAccount a join fetch a.store s where s.id = :storeId")
    Optional<DepositAccount> findByStoreIdForUpdate(@Param("storeId") Long storeId);
}