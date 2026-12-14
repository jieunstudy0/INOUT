package com.jstudy.inout.stock.repository;

import com.jstudy.inout.stock.entity.Vendor;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VendorRepository extends JpaRepository<Vendor, Long> {

    List<Vendor> findAllByOrderByNameAsc();

    boolean existsByName(String name);

    Optional<Vendor> findByName(String name);
}
