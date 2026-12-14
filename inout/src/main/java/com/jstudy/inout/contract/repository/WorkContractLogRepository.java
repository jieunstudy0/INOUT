package com.jstudy.inout.contract.repository;

import com.jstudy.inout.contract.entity.WorkContractLog;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkContractLogRepository extends JpaRepository<WorkContractLog, Long> {

    List<WorkContractLog> findAllByContract_IdOrderByIdAsc(Long contractId);
}
