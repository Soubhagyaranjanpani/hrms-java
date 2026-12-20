package com.hrms.increment.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
public class CreateIncrementCycleRequest {
    private String cycleName;
    private LocalDate effectiveDate;
    private Long reasonId;                 // a RevisionReason id, e.g. "Annual Increment"
    private Double defaultIncrementPercent;
}
