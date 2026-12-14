package com.jstudy.inout.common.auth.repository;


import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import com.jstudy.inout.common.auth.entity.Store;
import java.util.Optional;

@Repository
public interface StoreRepository extends JpaRepository<Store, Long> {

    Optional<Store> findByName(String name);

    Optional<Store> findFirstByNameEndingWithOrderByIdAsc(String suffix);

    /** 본사 사무실 행 ({@link Store#isHeadquarters()}와 같은 기준). 본사 관리자의 소속이다 */
    default Optional<Store> findHeadquarters() {
        return findFirstByNameEndingWithOrderByIdAsc(Store.HEADQUARTERS_SUFFIX);
    }
    
    
}