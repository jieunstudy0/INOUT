package com.jstudy.inout.leave.repository;

import com.jstudy.inout.leave.entity.LeaveDraft;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 항상 본인 번호(userId)와 함께 찾는다. 남의 신청서는 없는 것과 같다 */
public interface LeaveDraftRepository extends JpaRepository<LeaveDraft, Long> {

    List<LeaveDraft> findByUserIdOrderByUpdatedAtDescIdDesc(Long userId);

    Optional<LeaveDraft> findByIdAndUserId(Long id, Long userId);

    long countByUserId(Long userId);

    /** 신청하는 동안 잠근다. 두 번 눌러도 나중 것은 이미 없어진 신청서라 신청되지 않는다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM LeaveDraft d WHERE d.id = :id AND d.user.id = :userId")
    Optional<LeaveDraft> findMineWithLock(@Param("id") Long id, @Param("userId") Long userId);
}
