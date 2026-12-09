
package com.hrms.master.application;

import com.hrms.Recuirment.domain.City;
import com.hrms.Recuirment.domain.Country;
import com.hrms.Recuirment.domain.State;
import com.hrms.Recuirment.infrastructure.CityRepository;
import com.hrms.Recuirment.infrastructure.CountryRepository;
import com.hrms.Recuirment.infrastructure.StateRepository;
import com.hrms.audit.application.AuditService;
import com.hrms.audit.domain.AuditAction;
import com.hrms.audit.domain.AuditModule;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.security.DefaultResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.master.domain.Branch;
import com.hrms.master.dto.BranchUpdateReq;
import com.hrms.master.infrastructure.BranchRepository;


import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class UpdateBranchUseCase {

    private final BranchRepository branchRepository;
    private final CityRepository cityRepository;
    private final StateRepository stateRepository;
    private final CountryRepository countryRepository;
    private final AuditService auditService;

    public ApiResponse<DefaultResponse> execute(BranchUpdateReq request) {

        Branch branch = branchRepository.findById(request.getId())
                .orElseThrow(() ->
                        new RuntimeException("Branch not found"));

        String oldName = branch.getName();

        // Fetch City
        City city = cityRepository.findById(request.getCityId())
                .orElseThrow(() ->
                        new RuntimeException("City not found"));

        // Fetch State
        State state = stateRepository.findById(request.getStateId())
                .orElseThrow(() ->
                        new RuntimeException("State not found"));

        // Fetch Country
        Country country = countryRepository.findById(request.getCountryId())
                .orElseThrow(() ->
                        new RuntimeException("Country not found"));

        // Update branch details
        branch.setName(request.getName());
        branch.setAddress(request.getAddress());

        // Update Many-to-One relationships
        branch.setCity(city);
        branch.setState(state);
        branch.setCountry(country);

        branch.setPincode(request.getPincode());

        Branch updatedBranch = branchRepository.save(branch);

        // Audit Log
        auditService.log(
                AuditModule.EMPLOYEE,
                AuditAction.UPDATE,
                "Branch updated: " + oldName +
                        " → " + updatedBranch.getName(),
                null,
                "Branch Details",
                oldName,
                updatedBranch.getName(),
                "Branch information updated",
                updatedBranch.getId()
        );

        DefaultResponse res = new DefaultResponse();
        res.setMsg("Branch Updated Successfully");

        return ResponseUtils.createSuccessResponse(res, null);
    }
}
