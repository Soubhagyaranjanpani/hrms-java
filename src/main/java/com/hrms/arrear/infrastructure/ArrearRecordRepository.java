package com.hrms.arrear.infrastructure;

import com.hrms.arrear.domain.ArrearRecord;
import com.hrms.arrear.domain.ArrearStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ArrearRecordRepository extends JpaRepository<ArrearRecord, Long> {

    Optional<ArrearRecord> findByPayRevision_Id(Long payRevisionId);

    List<ArrearRecord> findByEmployee_IdOrderByFromYearMonthDesc(Long employeeId);

    List<ArrearRecord> findByStatus(ArrearStatus status);
}