package com.hrms.fnf.infrastructure;

import com.hrms.fnf.domain.FnfStatus;
import com.hrms.fnf.domain.FullAndFinalSettlement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FullAndFinalSettlementRepository extends JpaRepository<FullAndFinalSettlement, Long> {

    List<FullAndFinalSettlement> findByEmployee_IdOrderByIdDesc(Long employeeId);

    List<FullAndFinalSettlement> findByStatus(FnfStatus status);
}
