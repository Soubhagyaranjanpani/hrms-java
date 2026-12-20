package com.hrms.increment.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateProposalRequest {
    private Double incrementPercent; // overrides the cycle default for this one employee
}
