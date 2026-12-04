package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ClaimCategory;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** Body of PUT /claims/{claimId}: the header of a Draft. Lines are changed through the /lines endpoints. */
@Getter
@Setter
public class ClaimUpdateRequest {

    @NotNull(message = "Category is required")
    private ClaimCategory category;

    @Size(max = 50, message = "Project must be at most 50 characters")
    private String project;
}