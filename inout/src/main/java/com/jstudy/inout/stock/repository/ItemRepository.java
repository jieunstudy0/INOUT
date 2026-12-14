package com.jstudy.inout.stock.repository;

import org.springframework.data.domain.Pageable;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.jstudy.inout.stock.entity.Item;
import jakarta.persistence.LockModeType;

public interface ItemRepository extends JpaRepository<Item, Long> {
	
    boolean existsByName(String name); 

    Optional<Item> findByItemIdAndDeletedFalse(Long itemId);
    
    List<Item> findAllByDeletedFalse();

    /** AI 발주 초안용 — 협력사와 생산 공장(리드타임·생산 중단)을 함께 읽는다. 트랜잭션 밖에서 협력사를 읽어도 지연 로딩 오류가 나지 않게 */
    @Query("SELECT i FROM Item i LEFT JOIN FETCH i.vendor LEFT JOIN FETCH i.factory WHERE i.deleted = false ORDER BY i.itemId")
    List<Item> findAllActiveWithVendor();

    /** 공장 화면용 — 활성 상품을 생산 공장·분류와 함께 (공장이 없는 상품도 나오게 LEFT JOIN) */
    @Query("SELECT i FROM Item i LEFT JOIN FETCH i.factory JOIN FETCH i.category WHERE i.deleted = false ORDER BY i.name")
    List<Item> findAllActiveWithFactory();

    boolean existsByNameAndDeletedFalse(String name);

    Page<Item> findByNameContainingAndDeleted(String name, boolean deleted, Pageable pageable);

    Page<Item> findByDeleted(boolean deleted, Pageable pageable);

    @Query("SELECT i FROM Item i WHERE i.deleted = false AND i.currentStock <= i.minStockLevel")
    List<Item> findLowStockItems();

    @Query("SELECT i FROM Item i WHERE i.deleted = false AND i.currentStock = 0")
    List<Item> findOutOfStockItems();

    @Query("SELECT count(i) FROM Item i WHERE i.deleted = false AND i.currentStock <= i.minStockLevel")
    long countLowStockItems();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Item i where i.itemId = :id")
    Optional<Item> findByIdWithLock(@Param("id") Long id);

    @Query("SELECT COUNT(i) FROM Item i WHERE i.deleted = false AND i.currentStock = 0")
    long countOutOfStockItems();

    @Query("SELECT COUNT(i) FROM Item i WHERE i.deleted = false AND i.currentStock > i.minStockLevel")
    long countNormalStockItems();

    @Query("SELECT COUNT(i) FROM Item i WHERE i.deleted = false")
    long countActiveItems();

    @Query("SELECT i FROM Item i WHERE i.deleted = false AND i.currentStock > 0 AND i.currentStock <= i.minStockLevel")
    List<Item> findLowStockItemsAboveZero();
}
