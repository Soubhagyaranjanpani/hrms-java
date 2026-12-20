package com.hrms.increment.infrastructure;

import com.hrms.increment.domain.IncrementProposal;
import com.hrms.increment.domain.IncrementProposalStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface IncrementProposalRepository extends JpaRepository<IncrementProposal, Long> {

    Optional<IncrementProposal> findByCycle_IdAndEmployee_Id(Long cycleId, Long employeeId);

    List<IncrementProposal> findByCycle_Id(Long cycleId);

    List<IncrementProposal> findByCycle_IdAndStatus(Long cycleId, IncrementProposalStatus status);

    List<IncrementProposal> findByEmployee_IdOrderByIdDesc(Long employeeId);
}
