package com.hrms.increment.dto;

import com.hrms.increment.domain.IncrementCycleStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
public class IncrementCycleResponse {
    private Long id;
    private String cycleName;
    private LocalDate effectiveDate;
    private Long reasonId;
    private String reasonName;
    private Double defaultIncrementPercent;
    private IncrementCycleStatus status;
}
