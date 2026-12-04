package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ClaimCategory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/** Body of POST /claims. The claim is created as a Draft for the logged-in employee. */
@Getter
@Setter
public class ClaimCreateRequest {

    @NotNull(message = "Category is required")
    private ClaimCategory category;

    /** Optional: the project the expenses belong to. */
    @Size(max = 50, message = "Project must be at most 50 characters")
    private String project;

    @NotEmpty(message = "Add at least one expense line")
    @Size(max = 50, message = "A claim can have at most 50 lines")
    @Valid
    private List<ClaimLineRequest> lines;
}