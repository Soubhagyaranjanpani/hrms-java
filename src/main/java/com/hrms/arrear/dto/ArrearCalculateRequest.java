package com.hrms.arrear.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ArrearCalculateRequest {

    private Long payRevisionId;     // required — which revision this arrear is catching up

    /** Last month being caught up, "YYYY-MM". Required; must be >= the revision's effective month. */
    private String throughYearMonth;
}