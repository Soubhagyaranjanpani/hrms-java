package com.hrms.increment.infrastructure;

import com.hrms.increment.domain.IncrementCycle;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IncrementCycleRepository extends JpaRepository<IncrementCycle, Long> {
}
