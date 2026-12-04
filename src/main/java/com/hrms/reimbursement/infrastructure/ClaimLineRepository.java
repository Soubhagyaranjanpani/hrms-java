package com.hrms.reimbursement.infrastructure;

import com.hrms.reimbursement.domain.ClaimLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ClaimLineRepository extends JpaRepository<ClaimLine, Long> {

    List<ClaimLine> findByClaimIdOrderByLineIdAsc(Long claimId);

    /** Lines of many claims in one query (list pages and the export). */
    List<ClaimLine> findByClaimIdIn(Collection<Long> claimIds);

    /** A line only counts as found when it belongs to the claim in the URL. */
    Optional<ClaimLine> findByLineIdAndClaimId(Long lineId, Long claimId);

    /** The line that uses this bill file, if any (a bill can be attached to one line only). */
    Optional<ClaimLine> findFirstByBillFile(String billFile);
}