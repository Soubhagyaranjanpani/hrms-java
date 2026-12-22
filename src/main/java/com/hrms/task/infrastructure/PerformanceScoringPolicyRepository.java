package com.hrms.task.infrastructure;

import com.hrms.task.domain.PerformanceScoringPolicy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PerformanceScoringPolicyRepository extends JpaRepository<PerformanceScoringPolicy, Long> {

    Optional<PerformanceScoringPolicy> findFirstByIsOfficialTrueAndStatusOrderByIdDesc(String status);

    Optional<PerformanceScoringPolicy> findFirstByOrderByIdAsc();

    List<PerformanceScoringPolicy> findAllByOrderByIdDesc();
}
