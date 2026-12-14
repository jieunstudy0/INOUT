package com.jstudy.inout.order.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.jstudy.inout.order.entity.Cart;
import com.jstudy.inout.order.entity.CartDetail;
import com.jstudy.inout.stock.entity.Item;

public interface CartDetailRepository extends JpaRepository<CartDetail, Long> {  
 
    List<CartDetail> findAllByCart_User_Id(Long userId);

    @Query("SELECT cd FROM CartDetail cd " +
           "JOIN FETCH cd.cart c " +
           "JOIN FETCH c.user u " +
           "JOIN FETCH cd.item " +
           "WHERE cd.cartDetailId IN :ids")
    List<CartDetail> findWithCartAndUserByIds(@Param("ids") List<Long> ids);

    @Query("SELECT cd FROM CartDetail cd " +
           "JOIN FETCH cd.item " +
           "JOIN FETCH cd.cart c " +
           "JOIN FETCH c.user u " +
           "WHERE u.id = :userId AND cd.deleted = false")
    List<CartDetail> findWithItemByCartUserIdNotDeleted(@Param("userId") Long userId);
    
    /**
     * 장바구니에 지금 담겨 있는(삭제되지 않은) 같은 상품 줄.
     * 삭제·발주된 줄은 논리 삭제(deleted=true)로 남아 있으므로 반드시 제외한다 — 예전에는 삭제된 줄을 찾아
     * 수량만 올려, 담았다는 응답과 달리 장바구니에 보이지 않았다. 같은 상품의 삭제된 줄이 여러 개면 한 건 조회가 실패하기도 했다.
     */
    Optional<CartDetail> findFirstByCartAndItemAndDeletedFalseOrderByCartDetailIdDesc(Cart cart, Item item);

    @Modifying
    @Query("UPDATE CartDetail cd SET cd.deleted = true WHERE cd.cartDetailId IN :ids")
    void updateDeletedStatusInBatch(@Param("ids") List<Long> ids);

    /** 선택 삭제용 — 요청한 사람의 장바구니에 든 항목만 지운다 (남의 cartDetailId가 섞여 와도 건드리지 않음). */
    @Modifying
    @Query("UPDATE CartDetail cd SET cd.deleted = true " +
           "WHERE cd.cartDetailId IN :ids AND cd.cart.user.id = :userId AND cd.deleted = false")
    int updateDeletedStatusInBatchByUserId(@Param("ids") List<Long> ids, @Param("userId") Long userId);

    @Modifying
    @Query("UPDATE CartDetail cd SET cd.deleted = true " +
           "WHERE cd.cart.user.id = :userId AND cd.deleted = false")
    void updateAllDeletedStatusByUserId(@Param("userId") Long userId);
    
    
    @Query("SELECT COUNT(c) FROM CartDetail c WHERE c.cart.user.id = :userId AND c.deleted = false")
    int countCartItemsByUserId(@Param("userId") Long userId);
}
