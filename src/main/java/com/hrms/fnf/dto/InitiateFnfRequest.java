package com.hrms.fnf.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
public class InitiateFnfRequest {
    private Long employeeId;
    private LocalDate lastWorkingDay;

    /** Days short of the required notice period, if any. Omit or 0 if none. */
    private Integer noticePeriodShortfallDays;
}
