package com.jstudy.inout.contract.repository;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.contract.dto.ContractDtos;
import com.jstudy.inout.contract.entity.ContractStatus;
import com.jstudy.inout.contract.entity.WorkContract;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WorkContractRepository extends JpaRepository<WorkContract, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM WorkContract c WHERE c.id = :id")
    Optional<WorkContract> findByIdForUpdate(@Param("id") Long id);

    boolean existsByWorker_IdAndStatusIn(Long workerId, Collection<ContractStatus> statuses);

    Optional<WorkContract> findFirstByWorker_IdAndStore_IdAndStatusOrderByIdDesc(Long workerId, Long storeId, ContractStatus status);

    /**
     * 목록. 서명 그림(한 장에 수십 KB)까지 읽지 않게 필요한 칸만 가져온다.
     * draftOf: 보내기 전의 계약서(쓰는 중이거나 쓰다 지운 것)는 이 사람 것만 보인다 (점주·본사 목록은 null)
     */
    @Query("""
            SELECT new com.jstudy.inout.contract.dto.ContractDtos$Row(c.id, w.id, c.workerName, c.storeName, c.status,
                   c.startDate, c.endDate, c.wageType, c.wage, c.createdAt, c.completedAt, p.id)
            FROM WorkContract c JOIN c.worker w LEFT JOIN c.previous p
            WHERE (:workerId IS NULL OR w.id = :workerId)
              AND (:storeId IS NULL OR c.store.id = :storeId)
              AND c.status IN :statuses
              AND (c.sent = true OR w.id = :draftOf)
              AND (:keyword IS NULL OR c.workerName LIKE CONCAT('%', :keyword, '%'))
            ORDER BY c.id DESC
            """)
    Page<ContractDtos.Row> search(@Param("workerId") Long workerId, @Param("storeId") Long storeId,
                                  @Param("statuses") Collection<ContractStatus> statuses, @Param("draftOf") Long draftOf,
                                  @Param("keyword") String keyword, Pageable pageable);

    /** 이 매장에서 체결했거나 서명을 기다리는 계약서가 없는 직원 (퇴사·가입 대기 제외) */
    @Query("""
            SELECT DISTINCT u FROM User u JOIN u.userRoles ur JOIN ur.role r
            WHERE u.store.id = :storeId AND u.deleted = false AND r.roleName = 'ROLE_EMPLOYEE'
              AND u.status IN (com.jstudy.inout.common.auth.entity.UserStatus.ACTIVE, com.jstudy.inout.common.auth.entity.UserStatus.ON_LEAVE)
              AND NOT EXISTS (SELECT c.id FROM WorkContract c WHERE c.worker = u AND c.store.id = :storeId AND c.status IN :statuses)
            ORDER BY u.name, u.id
            """)
    List<User> findWorkersWithoutContract(@Param("storeId") Long storeId, @Param("statuses") Collection<ContractStatus> statuses);
}
