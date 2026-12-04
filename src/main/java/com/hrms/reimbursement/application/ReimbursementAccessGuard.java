package com.hrms.reimbursement.application;

import com.hrms.reimbursement.application.port.ReimbursementEmployee;
import com.hrms.reimbursement.application.port.ReimbursementEmployeePort;
import com.hrms.reimbursement.domain.ClaimStatus;
import com.hrms.reimbursement.domain.ReimbursementClaim;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Who may see a claim and who may act on it. Only reads the logged-in user and the claim; no database access
 * except the one lookup of the current employee.
 *
 * Rules:
 *  - Draft: only the owner can see or change it.
 *  - Pending Manager: the owner's reporting manager approves (or rejects).
 *  - Pending Finance: a Finance user approves (or rejects).
 *  - Approved: a Finance user records the payout.
 *  - Admin can act on every stage. Nobody can approve, reject or pay their own claim (unless allow-self-approval).
 */
@Component
@RequiredArgsConstructor
public class ReimbursementAccessGuard {

    private static final String ADMIN_ROLE = "Admin";

    private final ReimbursementEmployeePort employees;

    /** Role name (roles.name) of HR. HR can see every submitted claim but approves nothing. */
    @Value("${hrms.reimbursement.approval.hr-role:HR}")
    private String hrRole = "HR";

    /** Role name (roles.name) of the Finance stage. */
    @Value("${hrms.reimbursement.approval.finance-role:Finance}")
    private String financeRole = "Finance";

    /** false (default): nobody can approve, reject or pay their own claim. Set true only for local testing with one user. */
    @Value("${hrms.reimbursement.allow-self-approval:false}")
    private boolean allowSelfApproval = false;

    public ReimbursementActor currentActor() {
        return new ReimbursementActor(employees.currentEmployee(), hasRole(ADMIN_ROLE), hasRole(hrRole), hasRole(financeRole));
    }

    public boolean allowsSelfApproval() {
        return allowSelfApproval;
    }

    public boolean isOwner(ReimbursementActor me, ReimbursementClaim claim) {
        return claim.getEmpId() != null && claim.getEmpId().equals(me.employeeCode());
    }

    /** Only the employee who raised the claim (edit, submit, cancel). */
    public void assertOwner(ReimbursementActor me, ReimbursementClaim claim) {
        if (!isOwner(me, claim)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the employee who raised this claim can do this");
        }
    }

    /**
     * Read access: the owner; for submitted claims also Admin/HR/Finance and the owner's reporting manager.
     * claimant may be null if the employee record no longer exists.
     */
    public boolean canView(ReimbursementActor me, ReimbursementClaim claim, ReimbursementEmployee claimant) {
        if (isOwner(me, claim)) return true;
        if (claim.getStatus() == ClaimStatus.DRAFT) return false;
        if (me.seesAll()) return true;
        return claimant != null && me.employeeCode().equals(claimant.managerCode());
    }

    public void assertCanView(ReimbursementActor me, ReimbursementClaim claim, ReimbursementEmployee claimant) {
        if (!canView(me, claim, claimant)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not allowed to access this claim");
        }
    }

    /** Admin, HR or Finance only (payout lists, organisation-wide reports). */
    public void assertSeesAll(ReimbursementActor me) {
        if (!me.seesAll()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only HR, Finance or Admin can view this");
        }
    }

    /** true when it is this user's turn: the claim is pending and the user belongs to the stage that must act. */
    public boolean canActOnCurrentStep(ReimbursementActor me, ReimbursementClaim claim, ReimbursementEmployee claimant) {
        return actDeniedReason(me, claim, claimant) == null;
    }

    public void assertCanAct(ReimbursementActor me, ReimbursementClaim claim, ReimbursementEmployee claimant) {
        String reason = actDeniedReason(me, claim, claimant);
        if (reason != null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, reason);
        }
    }

    public boolean canMarkPaid(ReimbursementActor me, ReimbursementClaim claim) {
        return payDeniedReason(me, claim) == null;
    }

    public void assertCanMarkPaid(ReimbursementActor me, ReimbursementClaim claim) {
        String reason = payDeniedReason(me, claim);
        if (reason != null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, reason);
        }
    }

    /** null = allowed, otherwise the message to show. */
    private String actDeniedReason(ReimbursementActor me, ReimbursementClaim claim, ReimbursementEmployee claimant) {
        ClaimStatus status = claim.getStatus();
        if (status == null || !status.isPending()) {
            return "This claim is not waiting for approval";
        }
        if (!allowSelfApproval && isOwner(me, claim)) {
            return "You cannot approve or reject your own claim";
        }
        if (me.admin()) return null;

        boolean myTurn = status == ClaimStatus.PENDING_MANAGER
                ? claimant != null && me.employeeCode().equals(claimant.managerCode())
                : me.finance();
        return myTurn ? null
                : "Waiting for " + status.approverTitle() + ". You can act only when this claim reaches your stage";
    }

    private String payDeniedReason(ReimbursementActor me, ReimbursementClaim claim) {
        if (claim.getStatus() != ClaimStatus.APPROVED) {
            return "Only an Approved claim can be marked as paid";
        }
        if (!allowSelfApproval && isOwner(me, claim)) {
            return "You cannot mark your own claim as paid";
        }
        return me.admin() || me.finance() ? null : "Only Finance or Admin can mark a claim as paid";
    }

    private static boolean hasRole(String roleName) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || roleName == null) return false;
        String expected = "ROLE_" + roleName;
        return auth.getAuthorities().stream().anyMatch(a -> expected.equalsIgnoreCase(a.getAuthority()));
    }
}