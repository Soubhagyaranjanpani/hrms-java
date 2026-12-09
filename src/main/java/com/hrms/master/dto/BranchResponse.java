
package com.hrms.master.dto;

import lombok.Data;

@Data
public class BranchResponse {

    private Long id;
    private String code;
    private String name;
    private String address;

    private Long cityId;
    private String city;

    private Long stateId;
    private String state;

    private Long countryId;
    private String country;

    private String pincode;
    private Boolean isActive;
}
