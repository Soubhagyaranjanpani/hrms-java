
package com.hrms.master.dto;

import lombok.Data;

@Data
public class BranchUpdateReq {

    private Long id;

    private String code;
    private String name;
    private String address;

    private Long cityId;
    private Long stateId;
    private Long countryId;

    private String pincode;
}
