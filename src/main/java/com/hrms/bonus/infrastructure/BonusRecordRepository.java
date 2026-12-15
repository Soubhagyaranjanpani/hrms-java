package com.hrms.bonus.infrastructure;

import com.hrms.bonus.domain.BonusRecord;
import com.hrms.bonus.domain.BonusStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BonusRecordRepository extends JpaRepository<BonusRecord, Long> {

    Optional<BonusRecord> findByEmployee_IdAndFinancialYear(Long employeeId, String financialYear);

    List<BonusRecord> findByEmployee_IdOrderByFinancialYearDesc(Long employeeId);

    List<BonusRecord> findByFinancialYear(String financialYear);

    List<BonusRecord> findByFinancialYearAndStatus(String financialYear, BonusStatus status);
}