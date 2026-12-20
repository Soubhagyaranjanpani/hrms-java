package com.hrms.increment.dto;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class GenerateProposalsRequest {
    /**
     * Required, deliberately explicit rather than "all employees" - a batch
     * salary-change action should name who it affects, not infer a scope.
     */
    private List<Long> employeeIds;
}
