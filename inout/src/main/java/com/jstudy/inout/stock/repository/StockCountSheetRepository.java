package com.jstudy.inout.stock.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.jstudy.inout.stock.entity.StockCountSheet;
import com.jstudy.inout.stock.entity.StockCountStatus;
import jakarta.persistence.LockModeType;

public interface StockCountSheetRepository extends JpaRepository<StockCountSheet, Long> {

    boolean existsBySheetCode(String sheetCode);

    List<StockCountSheet> findAllByStore_IdOrderByIdDesc(Long storeId, Pageable pageable);

    List<StockCountSheet> findAllByStore_IdAndStatusOrderByIdDesc(Long storeId, StockCountStatus status, Pageable pageable);

    /**
     * 기준 실사표보다 나중에 제출된(시각이 같으면 나중에 만든) 다른 실사로 이미 반영된 매장 재고. 줄마다 [매장 재고 ID, 가장 최근 제출 시각].
     * 세지 않았거나 건너뛴 줄(appliedDiff 없음)은 넣지 않는다.
     */
    @Query("select l.storeStock.id, max(s.submittedAt) from StockCountLine l join l.sheet s " +
           "where s.store.id = :storeId and l.appliedDiff is not null " +
           "and (s.submittedAt > :since or (s.submittedAt = :since and s.id > :sheetId)) " +
           "group by l.storeStock.id")
    List<Object[]> findAppliedCountsAfter(@Param("storeId") Long storeId, @Param("sheetId") Long sheetId,
                                          @Param("since") LocalDateTime since);

    /** 기준 실사표보다 먼저 제출됐고(시각이 같으면 먼저 만들었고) 아직 승인 대기인 실사표의 ID. 나중에 낸 것부터. */
    @Query("select s.id from StockCountSheet s where s.store.id = :storeId " +
           "and (s.submittedAt < :before or (s.submittedAt = :before and s.id < :sheetId)) " +
           "and s.status = com.jstudy.inout.stock.entity.StockCountStatus.SUBMITTED order by s.submittedAt desc, s.id desc")
    List<Long> findWaitingIdsBefore(@Param("storeId") Long storeId, @Param("sheetId") Long sheetId,
                                    @Param("before") LocalDateTime before);

    /** 승인·반려처럼 상태를 바꾸는 처리는 같은 실사표를 두 번 반영하지 않도록 행 락을 잡는다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from StockCountSheet s where s.id = :id")
    Optional<StockCountSheet> findByIdWithLock(@Param("id") Long id);
}
