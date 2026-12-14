package com.jstudy.inout.stock.repository;

import com.jstudy.inout.stock.entity.ItemSupplyCost;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ItemSupplyCostRepository extends JpaRepository<ItemSupplyCost, Long> {

    @Query("SELECT c FROM ItemSupplyCost c JOIN FETCH c.vendor WHERE c.item.itemId IN :itemIds")
    List<ItemSupplyCost> findByItemIds(@Param("itemIds") Collection<Long> itemIds);
}
