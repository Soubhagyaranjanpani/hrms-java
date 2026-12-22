package com.hrms.reimbursement.infrastructure;

import com.hrms.reimbursement.domain.ClaimPayoutMode;
import com.hrms.reimbursement.domain.ClaimStatus;
import com.hrms.reimbursement.domain.ReimbursementClaim;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ReimbursementClaimRepository extends JpaRepository<ReimbursementClaim, Long> {

    /**
     * Loads the claim and locks its row until the transaction ends. Used by every action that changes a claim,
     * so two people approving the same claim at the same moment cannot both move it forward.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ReimbursementClaim c where c.claimId = :claimId")
    Optional<ReimbursementClaim> findForUpdate(@Param("claimId") Long claimId);

    List<ReimbursementClaim> findByStatusAndPayoutMode(ClaimStatus status, ClaimPayoutMode payoutMode);
}