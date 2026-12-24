package com.jstudy.inout.stock.repository;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.jstudy.inout.stock.entity.StoreStockChangeType;
import com.jstudy.inout.stock.entity.StoreStockHistory;

public interface StoreStockHistoryRepository extends JpaRepository<StoreStockHistory, Long> {

    @Query("SELECT h FROM StoreStockHistory h JOIN FETCH h.user " +
           "WHERE h.storeStock.id = :storeStockId ORDER BY h.id DESC")
    List<StoreStockHistory> findRecentByStoreStock(@Param("storeStockId") Long storeStockId, Pageable pageable);

    List<StoreStockHistory> findAllByStoreStock_Id(Long storeStockId);

    /** 기준 시각 이후 해당 종류의 기록이 있는 매장 재고 ID (실사표 '최근 사용' 대상) */
    @Query("SELECT DISTINCT h.storeStock.id FROM StoreStockHistory h " +
           "WHERE h.storeStock.store.id = :storeId AND h.type = :type AND h.createdAt >= :since")
    List<Long> findStoreStockIdsChangedSince(@Param("storeId") Long storeId,
                                             @Param("type") StoreStockChangeType type,
                                             @Param("since") LocalDateTime since);

    /** 기준 시각 이후 매장에서 사용한 수량. 줄마다 [상품 ID, 합계(양수)] */
    @Query("SELECT h.storeStock.item.itemId, -SUM(h.changeQty) FROM StoreStockHistory h " +
           "WHERE h.storeStock.store.id = :storeId AND h.type = com.jstudy.inout.stock.entity.StoreStockChangeType.USE " +
           "AND h.createdAt >= :since GROUP BY h.storeStock.item.itemId")
    List<Object[]> sumUsedByItem(@Param("storeId") Long storeId, @Param("since") LocalDateTime since);

    /** 매장 재고마다 해당 종류의 마지막 이력 번호. 줄마다 [매장 재고 ID, 이력 ID] */
    @Query("SELECT h.storeStock.id, MAX(h.id) FROM StoreStockHistory h " +
           "WHERE h.storeStock.store.id = :storeId AND h.type = :type GROUP BY h.storeStock.id")
    List<Object[]> findLastIds(@Param("storeId") Long storeId, @Param("type") StoreStockChangeType type);

    /**
     * 실사표를 만들 때 본 마지막 실사 이력보다 뒤에, 실사로 늘고 준 수량의 합. 줄마다 [매장 재고 ID, 합계].
     * 실사 이력은 매장 재고 행을 잠근 채 적으므로, 같은 매장 재고 안에서는 번호 순서가 곧 끝난 순서다.
     * 이력 번호를 적지 않은 예전 실사표는 만든 시각으로 비교한다.
     */
    @Query("SELECT h.storeStock.id, SUM(h.changeQty) FROM StockCountLine l JOIN l.sheet s " +
           "JOIN StoreStockHistory h ON h.storeStock = l.storeStock " +
           "WHERE s.id = :sheetId AND h.type = com.jstudy.inout.stock.entity.StoreStockChangeType.COUNT " +
           "AND (h.id > l.lastCountHistoryId OR (l.lastCountHistoryId IS NULL AND h.createdAt > s.createdAt)) " +
           "GROUP BY h.storeStock.id")
    List<Object[]> sumCountedAfterSheetCreated(@Param("sheetId") Long sheetId);
}
