package com.hrms.reimbursement.infrastructure;

import com.hrms.reimbursement.domain.ReimbursementClaimLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ReimbursementClaimLogRepository extends JpaRepository<ReimbursementClaimLog, Long> {

    /** Full history of one claim, oldest first. */
    List<ReimbursementClaimLog> findByClaimIdOrderByLogIdAsc(Long claimId);

    /** All entries of one action for many claims in one query (used to show rejection reasons on a list page). */
    List<ReimbursementClaimLog> findByClaimIdInAndActionOrderByLogIdAsc(Collection<Long> claimIds, String action);
}
