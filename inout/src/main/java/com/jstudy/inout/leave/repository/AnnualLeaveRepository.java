package com.jstudy.inout.leave.repository;

import com.jstudy.inout.leave.entity.AnnualLeave;
import com.jstudy.inout.leave.entity.LeaveStatus;
import com.jstudy.inout.leave.entity.LeaveType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AnnualLeaveRepository extends JpaRepository<AnnualLeave, Long> {

    @Query(value = "SELECT a FROM AnnualLeave a JOIN FETCH a.user WHERE a.user.id = :userId",
           countQuery = "SELECT COUNT(a) FROM AnnualLeave a WHERE a.user.id = :userId")
    Page<AnnualLeave> findByUserIdWithUser(@Param("userId") Long userId, Pageable pageable);

    /**
     * 점주 연차 관리: 지금 우리 매장에 속한 직원의 신청만 본다. 상태·종류·직원 이름은 null이면 그 조건을 끈다.
     */
    @Query(value = "SELECT a FROM AnnualLeave a JOIN FETCH a.user u JOIN FETCH u.store us LEFT JOIN FETCH a.store " +
                   "WHERE us.id = :storeId AND (:status IS NULL OR a.status = :status) " +
                   "AND (:type IS NULL OR a.type = :type) AND (:keyword IS NULL OR u.name LIKE CONCAT('%', :keyword, '%'))",
           countQuery = "SELECT COUNT(a) FROM AnnualLeave a JOIN a.user u " +
                        "WHERE u.store.id = :storeId AND (:status IS NULL OR a.status = :status) " +
                        "AND (:type IS NULL OR a.type = :type) AND (:keyword IS NULL OR u.name LIKE CONCAT('%', :keyword, '%'))")
    Page<AnnualLeave> findForOwner(
            @Param("storeId") Long storeId,
            @Param("status") LeaveStatus status,
            @Param("type") LeaveType type,
            @Param("keyword") String keyword,
            Pageable pageable);

    @Query(value = "SELECT a FROM AnnualLeave a JOIN FETCH a.user u LEFT JOIN FETCH u.store LEFT JOIN FETCH a.processor WHERE a.id = :leaveId")
    Optional<AnnualLeave> findByIdWithUser(@Param("leaveId") Long leaveId);

    /**
     * 본사 연차 현황: 상태·매장(연차를 쓴 매장)·종류·직원 이름으로 거른다. null이면 그 조건을 끈다.
     * 매장 이름을 함께 보여 주려고 연차의 매장과 직원의 지금 매장을 같이 읽는다.
     */
    @Query(value = "SELECT a FROM AnnualLeave a JOIN FETCH a.user u LEFT JOIN FETCH u.store LEFT JOIN FETCH a.store s " +
                   "WHERE (:status IS NULL OR a.status = :status) AND (:storeId IS NULL OR s.id = :storeId) " +
                   "AND (:type IS NULL OR a.type = :type) AND (:keyword IS NULL OR u.name LIKE CONCAT('%', :keyword, '%'))",
           countQuery = "SELECT COUNT(a) FROM AnnualLeave a JOIN a.user u LEFT JOIN a.store s " +
                        "WHERE (:status IS NULL OR a.status = :status) AND (:storeId IS NULL OR s.id = :storeId) " +
                        "AND (:type IS NULL OR a.type = :type) AND (:keyword IS NULL OR u.name LIKE CONCAT('%', :keyword, '%'))")
    Page<AnnualLeave> findForHq(
            @Param("storeId") Long storeId,
            @Param("status") LeaveStatus status,
            @Param("type") LeaveType type,
            @Param("keyword") String keyword,
            Pageable pageable);

    /** 처리하는 동안 다른 사람이 같은 신청을 바꾸지 못하게 잠근다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM AnnualLeave a JOIN FETCH a.user WHERE a.id = :leaveId")
    Optional<AnnualLeave> findByIdWithLock(@Param("leaveId") Long leaveId);

    /** 아직 살아 있는 신청 (반려·취소 제외), 늦은 날짜부터 */
    @Query("SELECT a FROM AnnualLeave a WHERE a.user.id = :userId AND a.endDate >= :from " +
           "AND a.status NOT IN (com.jstudy.inout.leave.entity.LeaveStatus.REJECTED, com.jstudy.inout.leave.entity.LeaveStatus.CANCELLED) " +
           "ORDER BY a.startDate DESC, a.id DESC")
    List<AnnualLeave> findOpenByUserId(@Param("userId") Long userId, @Param("from") LocalDate from);

    /** 반려·취소하지 않은 다른 신청과 날짜가 겹치는지. exceptId: 날짜를 바꾸려는 신청 자신 (새 신청이면 null) */
    @Query("SELECT CASE WHEN COUNT(a) > 0 THEN true ELSE false END FROM AnnualLeave a " +
           "WHERE a.user.id = :userId AND (:exceptId IS NULL OR a.id <> :exceptId) " +
           "AND a.status NOT IN (com.jstudy.inout.leave.entity.LeaveStatus.REJECTED, com.jstudy.inout.leave.entity.LeaveStatus.CANCELLED) " +
           "AND a.startDate <= :endDate AND a.endDate >= :startDate")
    boolean existsOverlapping(
            @Param("userId") Long userId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("exceptId") Long exceptId);

    @Query("SELECT a FROM AnnualLeave a WHERE a.user.id = :userId AND a.status = :status")
    List<AnnualLeave> findByUserIdAndStatus(
            @Param("userId") Long userId,
            @Param("status") LeaveStatus status);

    @Query("SELECT COUNT(a) FROM AnnualLeave a WHERE a.user.store.id = :storeId AND a.status = :status")
    long countByStoreIdAndStatus(@Param("storeId") Long storeId, @Param("status") LeaveStatus status);
}
